#!/usr/bin/env bash
# Run only against a disposable, loopback-only Halo. Never use an existing site's database.
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^version=//p' gradle.properties)
candidate=${EQUIPMENT_JAR:-"build/libs/han-equipment-$version.jar"}
if [[ ! -f $candidate || ! -f $candidate.sha256 ]]; then
    echo "Missing $candidate or its checksum. Run ./gradlew verifyPluginArchive first." >&2
    exit 1
fi
(cd "$(dirname "$candidate")" && sha256sum --check "$(basename "$candidate").sha256")
work=$(mktemp -d)
server=
cleanup() {
    if [[ -n $server ]]; then
        kill "$server" 2>/dev/null || true
        wait "$server" 2>/dev/null || true
    fi
    rm -rf -- "$work"
}
trap cleanup EXIT

# 2.0.0 was committed before a release tag was created.
if [[ -z ${LEGACY_JAR:-} ]]; then
    mkdir "$work/legacy"
    git archive 9dd81c07fe22b4bd589179f8cc7887a92cec3e0e | tar -x -C "$work/legacy"
    (cd "$work/legacy" && ./gradlew verifyPluginArchive --console=plain)
    LEGACY_JAR="$work/legacy/build/libs/han-equipment-2.0.0.jar"
fi
if [[ -z ${HALO_JAR:-} ]]; then
    HALO_JAR="$work/halo-2.28.1.jar"
    curl -fsSL --retry 3 -o "$HALO_JAR" \
        https://github.com/halo-dev/halo/releases/download/v2.28.1/halo-2.28.1.jar
fi
printf '93130feea1fffc61f6a1e079ef70739203d33efefbc027e3f96dc0073cad4dc7  %s\n' "$HALO_JAR" | sha256sum -c -
halo=$(realpath "$HALO_JAR")
(
    cd "$work"
    # Do not inherit local Spring profiles, configuration or database URLs.
    exec env -i PATH="$PATH" HOME="$work" java -Xmx768m -Duser.home="$work" -jar "$halo" \
        --server.address=127.0.0.1 --server.port=0 --halo.work-dir="$work/site" \
        --spring.output.ansi.enabled=never
) >"$work/halo.log" 2>&1 &
server=$!
for _ in {1..120}; do
    if [[ -s $work/halo.log ]] && grep -q 'Started Application in' "$work/halo.log"; then
        break
    fi
    kill -0 "$server" 2>/dev/null || break
    sleep 1
done
port=$(sed -nE 's/.*Netty started on port ([0-9]+).*/\1/p' "$work/halo.log")
if [[ -z $port ]] || ! node ui/e2e/migration.mjs "$port" "$LEGACY_JAR" "$candidate" "$version"; then
    tail -100 "$work/halo.log" >&2
    exit 1
fi
