"""Navigation contract tests for the mobile shell, without a live database."""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "winner_android/app/src/main/java/cn/winnerclub/assistant/pilot"
SCRIPTS = ROOT / "winner_android/scripts"


def test_every_index_entry_has_a_handler():
    hub = (JAVA / "LocalHubActivity.java").read_text("utf8")
    index = (JAVA / "HomeIndex.java").read_text("utf8")
    items = re.findall(r'^\s*\{"([a-z]+)",', index, re.M)
    assert len(items) == len(set(items)) >= 33
    for key in items:
        assert f'case "{key}":' in hub, key
    for alias in ["电脑配对","个人工作空间","甘特图","跨群助手","资源中心","群消息提醒","信任","业务离线工作区"]:
        assert alias in index


def test_original_entry_points_remain():
    hub = (JAVA / "LocalHubActivity.java").read_text("utf8")
    assert "classic" in hub and "modernPage();" in hub
    for page in ["LibraryActivity", "MainActivity", "ClubActivity", "OfflineWorkspaceActivity",
                 "OfflineActivity", "DraftActivity", "PairedHostsActivity"]:
        assert page+".class" in hub
    screen = (JAVA / "ClubActivity.java").read_text("utf8")
    for action in ["wireMenu","trustCenter","roomOptions","checkSources","desk","ACTION_CREATE_DOCUMENT"]:
        assert action in screen
    assert "HomeIndex.TABS" in screen and "HomeIndex.TABS" in hub


def test_navigation_uses_existing_permissions():
    js = (SCRIPTS / "club.js").read_text("utf8")
    assert "hasRole(node.dataset.minRole)" in js
    assert "node.style.display!=='none'" in js
    assert "available.map(key).filter" in js
