from rest_framework.pagination import CursorPagination


class DefaultCursorPagination(CursorPagination):
    """Stable, cursor-based pagination (works well with Android Paging 3)."""

    page_size = 20
    page_size_query_param = "page_size"
    max_page_size = 50
    ordering = ("-created_at", "-id")
