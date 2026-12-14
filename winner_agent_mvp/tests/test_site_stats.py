import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from site_stats import SiteStats


def test_site_stats_counts_page_views_and_unique_browser_once(tmp_path):
    stats = SiteStats(tmp_path)
    browser_id = "8f14e45f-ea2b-41c1-99b4-0732d4b4fe7c"

    assert stats.record_view(browser_id) == {"page_views": 1, "visitors": 1}
    assert stats.record_view(browser_id) == {"page_views": 2, "visitors": 1}
    assert stats.record_view("0cc175b9-c0f1-41c1-8b10-0cc175b9c0f1") == {"page_views": 3, "visitors": 2}


def test_site_stats_rejects_invalid_visitor_id(tmp_path):
    with pytest.raises(ValueError):
        SiteStats(tmp_path).record_view("not-a-uuid")
