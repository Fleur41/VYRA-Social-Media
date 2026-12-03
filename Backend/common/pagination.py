from rest_framework.pagination import BasePagination, CursorPagination
from rest_framework.response import Response
from rest_framework.utils.urls import remove_query_param, replace_query_param


class DefaultCursorPagination(CursorPagination):
    """Stable, cursor-based pagination (works well with Android Paging 3)."""

    page_size = 20
    page_size_query_param = "page_size"
    max_page_size = 50
    ordering = ("-created_at", "-id")


class RankedPagination(BasePagination):
    """
    Page numbers for relevance-ordered results (search, explore), where there's no stable
    column for a cursor. Same response shape as the cursor lists: {next, previous, results}.
    Never counts the whole result set, and stops at MAX_PAGE so deep pages can't be abused.
    Works on querysets and on plain lists (pre-ranked ids).
    """

    page_size = 20
    max_page_size = 50
    max_page = 50

    def paginate_queryset(self, queryset, request, view=None):
        self.request = request
        try:
            self.page = max(1, int(request.query_params.get("page", 1)))
            size = int(request.query_params.get("page_size", self.page_size))
        except ValueError:
            self.page, size = 1, self.page_size
        if self.page > self.max_page:
            self.has_next, self.size = False, self.page_size
            return []
        self.size = max(1, min(size, self.max_page_size))
        start = (self.page - 1) * self.size
        items = list(queryset[start : start + self.size + 1])
        self.has_next = len(items) > self.size and self.page < self.max_page
        return items[: self.size]

    def _link(self, page):
        url = self.request.build_absolute_uri()
        return replace_query_param(url, "page", page) if page > 1 else remove_query_param(url, "page")

    def get_paginated_response(self, data):
        return Response(
            {
                "next": self._link(self.page + 1) if self.has_next else None,
                "previous": self._link(self.page - 1) if self.page > 1 else None,
                "results": data,
            }
        )

    def get_paginated_response_schema(self, schema):
        return {
            "type": "object",
            "required": ["results"],
            "properties": {
                "next": {"type": "string", "nullable": True, "format": "uri"},
                "previous": {"type": "string", "nullable": True, "format": "uri"},
                "results": schema,
            },
        }

    def get_schema_operation_parameters(self, view):
        return [
            {"name": "page", "in": "query", "required": False, "schema": {"type": "integer", "minimum": 1}},
            {"name": "page_size", "in": "query", "required": False, "schema": {"type": "integer", "maximum": 50}},
        ]
