#!/usr/bin/env bash
# Capture public responses for parser regression tests. Never save signed redirect URLs.
set -euo pipefail
mkdir hf-fixtures
cd hf-fixtures
base=https://huggingface.co
api="$base/api/models"
capture() {
    local name=$1 url=$2
    curl -fsSL --retry 2 --max-time 45 --max-filesize 8388608 -D - "$url" -o "$name.json" |
        grep -Ei '^(HTTP/|link:|content-length:|content-range:|content-type:)' > "$name.headers"
    local next
    next=$(sed -nE 's/^[Ll]ink:.*<([^>]+)>; rel="next".*/\1/p' "$name.headers")
    if [[ $next == "$api"?* ]]; then
        curl -fsS --max-time 45 --max-filesize 8388608 "$next" -o "$name-next.json"
    fi
}
capture info "$api/kuln4/ziryab-lite?blobs=true"
sha=$(jq -er .sha info.json)
capture tree "$api/kuln4/ziryab-lite/tree/$sha?recursive=true&expand=false"
jq '.[]|select(.path|endswith(".gguf"))' tree.json
capture targeted "$api?pipeline_tag=automatic-speech-recognition&search=ziryab&full=true&cardData=true"
capture broad "$api?pipeline_tag=automatic-speech-recognition&filter=gguf&gated=false&limit=30&full=true&cardData=true"
for lane in 'apps=transcribe.cpp' 'filter=transcribe.cpp' 'filter=ar&filter=gguf' 'filter=ary' 'author=handy-computer'; do
    capture "$lane" "$api?pipeline_tag=automatic-speech-recognition&$lane&limit=5&full=true" || continue
    [[ -s "$lane.json" ]] || continue
    jq -r '.[].id' "$lane.json"
done
capture projection "$api?search=ziryab&expand=tags&expand=sha&expand=cardData" || true
capture card "$base/kuln4/ziryab-lite/resolve/$sha/README.md" || true
curl -fsSL --max-time 30 --max-filesize 262144 -H 'Accept-Encoding: identity' -r 0-262143 -D - \
    "$base/kuln4/ziryab-lite/resolve/$sha/gguf/ziryab-lite-Q8_0.gguf" -o prefix.bin |
    grep -Ei '^(HTTP/|content-range:|content-length:)' >range.headers || true
head -c 24 prefix.bin | od -t x1 || true
