from datetime import timedelta

from drf_spectacular.utils import extend_schema, extend_schema_view
from rest_framework.exceptions import ValidationError
from rest_framework.response import Response
from rest_framework.views import APIView

from .metrics import METRICS, dimensions
from .models import DailyMetric
from .permissions import CanViewAnalytics
from .serializers import DailyQuerySerializer, DailyResultSerializer, MetricInfoSerializer
from .timeutil import today

MAX_DAYS = 366


@extend_schema(tags=["analytics"], responses=MetricInfoSerializer(many=True))
class MetricListView(APIView):
    """What VYRA counts, where each number comes from, and its breakdowns. Staff only."""

    permission_classes = [CanViewAnalytics]

    def get(self, request):
        return Response(
            [
                {"name": m.name, "description": m.description, "source": m.source, "dimensions": list(m.dimensions)}
                for m in METRICS.values()
            ]
        )


@extend_schema_view(
    get=extend_schema(
        tags=["analytics"],
        parameters=[DailyQuerySerializer],
        responses=DailyResultSerializer,
    )
)
class DailyMetricsView(APIView):
    """
    Daily totals for a date range (UTC days, at most a year). Every day in the range is listed;
    `value` is null for days not computed yet (roll-ups run after midnight UTC). Staff only.
    """

    permission_classes = [CanViewAnalytics]

    def get(self, request):
        ser = DailyQuerySerializer(data=request.query_params)
        ser.is_valid(raise_exception=True)
        q = ser.validated_data
        names = [n.strip() for n in q["metrics"].split(",") if n.strip()]
        unknown = [n for n in names if n not in METRICS]
        if not names or unknown:
            raise ValidationError({"metrics": [f"Unknown metrics: {', '.join(unknown) or '(none given)'}."]})
        end = q.get("end") or today()
        start = q.get("start") or end - timedelta(days=29)
        if start > end or (end - start).days >= MAX_DAYS:
            raise ValidationError({"start": [f"Give a range of at most {MAX_DAYS} days, oldest first."]})

        stored = {
            (row.metric, row.dimension, row.date): row.value
            for row in DailyMetric.objects.filter(metric__in=names, date__gte=start, date__lte=end)
        }
        days = [start + timedelta(days=i) for i in range((end - start).days + 1)]
        series = []
        for name in names:
            for dimension in dimensions(name) if q["breakdown"] else ("",):
                series.append(
                    {
                        "metric": name,
                        "dimension": dimension,
                        "points": [{"date": d, "value": stored.get((name, dimension, d))} for d in days],
                    }
                )
        return Response(DailyResultSerializer({"start": start, "end": end, "series": series}).data)
