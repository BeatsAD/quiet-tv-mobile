"""Check native UI component colors and typography against AssistantTheme."""
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1] / "android/app/src/main/java/home/quiet/mobile/ui"
issues = []
for source in sorted(root.rglob("*.kt")):
    if source.name == "AssistantTheme.kt":
        continue
    for number, line in enumerate(source.read_text().splitlines(), 1):
        if re.search(r"fontSize\s*=\s*\d|Color\(\s*0[xX]", line):
            issues.append(f"{source.name}:{number}: 请使用 AssistantTheme 中的字号或色值")
if issues:
    sys.exit("\n".join(issues))
print("手机界面字号与颜色检查通过")
