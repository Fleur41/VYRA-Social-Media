from rest_framework import serializers


class MetricInfoSerializer(serializers.Serializer):
    name = serializers.CharField()
    description = serializers.CharField()
    source = serializers.ChoiceField(choices=["rollup", "counter"])
    dimensions = serializers.ListField(child=serializers.CharField())


class DailyQuerySerializer(serializers.Serializer):
    metrics = serializers.CharField(help_text="Comma-separated metric names (see analytics/metrics/)")
    start = serializers.DateField(required=False, help_text="UTC day; default 30 days before `end`")
    end = serializers.DateField(required=False, help_text="UTC day, inclusive; default today")
    breakdown = serializers.BooleanField(default=False, help_text="Include breakdowns besides the total")


class PointSerializer(serializers.Serializer):
    date = serializers.DateField()
    value = serializers.IntegerField(allow_null=True, help_text="null: not computed for that day")


class SeriesSerializer(serializers.Serializer):
    metric = serializers.CharField()
    dimension = serializers.CharField(help_text="Empty for the total")
    points = PointSerializer(many=True)


class DailyResultSerializer(serializers.Serializer):
    start = serializers.DateField()
    end = serializers.DateField()
    series = SeriesSerializer(many=True)
