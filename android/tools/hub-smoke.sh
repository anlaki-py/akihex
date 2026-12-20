#!/usr/bin/env bash
# Exercise the pinned CPU backend on synthetic speech. No microphone or private inputs.
set -euo pipefail
espeak-ng -v en -w english.wav "This is a short speech recognition test."
espeak-ng -v ar -w arabic.wav "مرحبا بكم في تجربة التعرف على الكلام"
espeak-ng -v ar -w darija.wav "سلام كيداير لاباس عليك شنو كاين اليوم"
espeak-ng -v fr -w french.wav "Bonjour, comment ça va?"
sox english.wav -r 16000 en.wav
sox arabic.wav -r 16000 ar.wav
sox darija.wav french.wav english.wav -r 16000 mixed.wav
run_model() {
    local id=$1 rev=$2 file=$3
    shift 3
    local info hash sha
    info=$(curl -fsSL --retry 2 "https://huggingface.co/api/models/$id/revision/$rev?blobs=true")
    sha=$(jq -er .sha <<<"$info")
    hash=$(jq -er --arg path "$file" '.siblings[]|select(.rfilename==$path)|.lfs.sha256' <<<"$info")
    echo "$id@$sha $file"
    curl -fsSL --retry 2 "https://huggingface.co/$id/resolve/$sha/$file" -o model.gguf
    echo "$hash  model.gguf" | sha256sum -c -
    for clip in "$@"; do
        HEX_LANGUAGE="" /usr/bin/time -f 'RSS %M KiB, elapsed %e seconds' android/core/target/release/examples/smoke model.gguf "$clip"
    done
}
run_model handy-computer/parakeet-unified-en-0.6b-gguf 7e948f21b7bdbac698d3318db9d350f1096f3b6c parakeet-unified-en-0.6b-Q8_0.gguf en.wav
run_model handy-computer/Qwen3-ASR-0.6B-gguf 7e7c69a577fa2725dfedbe34b5e999336e30a19b Qwen3-ASR-0.6B-Q4_K_M.gguf ar.wav
for quant in Q4_K_M Q8_0; do
    run_model kuln4/ziryab-lite 795391ff83be9ca02376912ba37ae25d7b659f27 "gguf/ziryab-lite-$quant.gguf" ar.wav mixed.wav
done
