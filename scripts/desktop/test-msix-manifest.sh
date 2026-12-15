#!/usr/bin/env bash
# Self-test of scripts/desktop/msix-manifest.py: the package identity comes from the environment, every placeholder
# of the template is filled, a missing value or a bad version stops it, and the version follows the Store's rules.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
export TEMPLATE=desktop-shell/windows/AppxManifest.xml
fail=0

fill() { # fill <version> <out>, identity from the environment
  python3 -I scripts/desktop/msix-manifest.py "$TEMPLATE" "$1" "$2"
}
export -f fill # used in the bash -c checks below
expect() { # expect <description> <command...>
  local what=$1; shift
  if "$@"; then echo "ok    $what"; else echo "FAIL  $what"; fail=1; fi
}

export MS_PACKAGE_IDENTITY_NAME='Example.Package' MS_PUBLISHER_ID='CN=00000000-1111-2222-3333-444444444444' \
  MS_PUBLISHER_DISPLAY_NAME='Example & <Publisher>'
expect "fills the template" fill 0.57.0 "$WORK/a.xml"
expect "no placeholder left" bash -c "! grep -q '{{' '$WORK/a.xml'"
expect "well-formed XML" python3 -I -c "import sys, xml.dom.minidom; xml.dom.minidom.parse(sys.argv[1])" "$WORK/a.xml"
attr() { # attr <file> <element local name> <attribute>
  python3 -I - "$@" <<'PY'
import sys
import xml.etree.ElementTree as ET
for el in ET.parse(sys.argv[1]).iter():
    if el.tag.rsplit("}", 1)[-1] == sys.argv[2]:
        print(el.get(sys.argv[3]) if len(sys.argv) > 3 else el.text)
        break
PY
}
expect "identity name" test "$(attr "$WORK/a.xml" Identity Name)" = 'Example.Package'
expect "publisher" test "$(attr "$WORK/a.xml" Identity Publisher)" = 'CN=00000000-1111-2222-3333-444444444444'
expect "publisher display name, escaped" test "$(attr "$WORK/a.xml" PublisherDisplayName)" = 'Example & <Publisher>'
# The Store refuses a first section of 0 and keeps the fourth for itself: major + 1, revision 0
expect "0.57.0 -> 1.57.0.0" test "$(attr "$WORK/a.xml" Identity Version)" = '1.57.0.0'
expect "fills 1.0.0" fill 1.0.0 "$WORK/b.xml"
expect "1.0.0 -> 2.0.0.0 (stays above every 0.y.z)" test "$(attr "$WORK/b.xml" Identity Version)" = '2.0.0.0'
expect "fills 0.0.0" fill 0.0.0 "$WORK/c.xml"
expect "0.0.0 (CI build) -> 1.0.0.0" test "$(attr "$WORK/c.xml" Identity Version)" = '1.0.0.0'
for pair in 0.58.3=1.58.3.0 1.2.3=2.2.3.0; do
  expect "fills ${pair%=*}" fill "${pair%=*}" "$WORK/v.xml"
  expect "${pair%=*} -> ${pair#*=}" test "$(attr "$WORK/v.xml" Identity Version)" = "${pair#*=}"
done
expect "x64" test "$(attr "$WORK/a.xml" Identity ProcessorArchitecture)" = 'x64'
expect "write virtualization off" test "$(attr "$WORK/a.xml" FileSystemWriteVirtualization)" = 'disabled'
expect "full trust and unvirtualized resources" bash -c \
  "grep -q 'Name=\"runFullTrust\"' '$WORK/a.xml' && grep -q 'Name=\"unvirtualizedResources\"' '$WORK/a.xml'"

# Variant V (fallback): write virtualization on, without the restricted capability for it
expect "variant U named explicitly" python3 -I scripts/desktop/msix-manifest.py "$TEMPLATE" 0.57.0 "$WORK/u.xml" U
expect "variant U is the default" cmp -s "$WORK/a.xml" "$WORK/u.xml"
expect "fills variant V" python3 -I scripts/desktop/msix-manifest.py "$TEMPLATE" 0.57.0 "$WORK/var-v.xml" V
expect "V: well-formed XML" python3 -I -c "import sys, xml.dom.minidom; xml.dom.minidom.parse(sys.argv[1])" "$WORK/var-v.xml"
expect "V: no FileSystemWriteVirtualization element" bash -c "! grep -q '<desktop6:FileSystemWriteVirtualization' '$WORK/var-v.xml'"
expect "V: no unvirtualizedResources" bash -c "! grep -q 'unvirtualizedResources' '$WORK/var-v.xml'"
expect "V: full trust" grep -q 'Name="runFullTrust"' "$WORK/var-v.xml"
expect "V: same identity" test "$(attr "$WORK/var-v.xml" Identity Name)" = 'Example.Package'
expect "an unknown variant stops it" bash -c \
  "! python3 -I scripts/desktop/msix-manifest.py '$TEMPLATE' 0.57.0 '$WORK/e.xml' W 2>/dev/null"

expect "a bad version stops it" bash -c "! fill 0.57 '$WORK/d.xml' 2>/dev/null"
expect "a section above 65535 stops it" bash -c "! fill 0.65536.0 '$WORK/d.xml' 2>/dev/null"
for v in MS_PACKAGE_IDENTITY_NAME MS_PUBLISHER_ID MS_PUBLISHER_DISPLAY_NAME; do
  expect "without $v it stops" bash -c "! env -u $v python3 -I scripts/desktop/msix-manifest.py '$TEMPLATE' 0.57.0 '$WORK/e.xml' 2>/dev/null"
  expect "with an empty $v it stops" bash -c "! env $v= python3 -I scripts/desktop/msix-manifest.py '$TEMPLATE' 0.57.0 '$WORK/e.xml' 2>/dev/null"
done
expect "a publisher without CN= stops it" bash -c \
  "! MS_PUBLISHER_ID=Example python3 -I scripts/desktop/msix-manifest.py '$TEMPLATE' 0.57.0 '$WORK/e.xml' 2>/dev/null"
expect "nothing written on failure" test ! -e "$WORK/e.xml"

if [ "$fail" = 0 ]; then echo "test-msix-manifest: OK"; else echo "test-msix-manifest: FAILED"; exit 1; fi
