#!/usr/bin/env bash
# Makes sure cargo is there on a runner (#80). The runners in use have it; when one does not, rustup-init is taken in
# a fixed version from static.rust-lang.org and checked against a pinned SHA-256 before it runs (no unpinned script).
# To move to a newer rustup: take the version and the four hashes from
# https://static.rust-lang.org/rustup/archive/<version>/<target>/rustup-init.sha256 and change them here.
set -euo pipefail
if command -v cargo >/dev/null; then
  echo "cargo is there: $(cargo --version)"
else
  VERSION=1.28.2
  case "$(uname -s)-$(uname -m)" in
    Linux-x86_64) TARGET=x86_64-unknown-linux-gnu; SHA=20a06e644b0d9bd2fbdbfd52d42540bdde820ea7df86e92e533c073da0cdd43c ;;
    Linux-aarch64) TARGET=aarch64-unknown-linux-gnu; SHA=e3853c5a252fca15252d07cb23a1bdd9377a8c6f3efa01531109281ae47f841c ;;
    Darwin-arm64) TARGET=aarch64-apple-darwin; SHA=20ef5516c31b1ac2290084199ba77dbbcaa1406c45c1d978ca68558ef5964ef5 ;;
    Darwin-x86_64) TARGET=x86_64-apple-darwin; SHA=9c331076f62b4d0edeae63d9d1c9442d5fe39b37b05025ec8d41c5ed35486496 ;;
    *) echo "cargo is missing on this runner and no rustup-init is pinned for $(uname -s)-$(uname -m)" >&2; exit 1 ;;
  esac
  DIR=$(mktemp -d)
  trap 'rm -rf "${DIR:?}"' EXIT
  curl -sSfL --retry 3 -o "$DIR/rustup-init" "https://static.rust-lang.org/rustup/archive/$VERSION/$TARGET/rustup-init"
  echo "$SHA  $DIR/rustup-init" > "$DIR/sum"
  if command -v sha256sum >/dev/null; then sha256sum -c "$DIR/sum"; else shasum -a 256 -c "$DIR/sum"; fi
  chmod +x "$DIR/rustup-init"
  "$DIR/rustup-init" -y --profile minimal
fi
if [ -n "${GITHUB_PATH:-}" ]; then
  echo "$HOME/.cargo/bin" >> "$GITHUB_PATH"
fi
