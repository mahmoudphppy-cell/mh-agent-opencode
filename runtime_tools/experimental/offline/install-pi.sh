#!/bin/sh
# Pi coding agent + local Qwen3 model, pinned and verified. Requires Alpine 3.24.
set -eu
export PATH=/usr/local/bin:/usr/bin:/bin:/sbin
apk add --no-cache llama-server nodejs npm ca-certificates curl
npm install --global '@mariozechner/pi-coding-agent@0.73.1'
mkdir -p /root/.mh-agent-local/models
model=/root/.mh-agent-local/models/qwen3-0.6b-q8.gguf
hash=9465e63a22add5354d9bb4b99e90117043c7124007664907259bd16d043bb031
if [ -f "$model" ] && echo "$hash  $model" | sha256sum -c - >/dev/null 2>&1; then
  echo 'Verified existing local model'
else
  tmp="$model.download"
  trap 'rm -f "$tmp"' EXIT INT TERM
  curl -fL --retry 2 --connect-timeout 30 'https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/resolve/23749fefcc72300e3a2ad315e1317431b06b590a/Qwen3-0.6B-Q8_0.gguf?download=1' -o "$tmp"
  echo "$hash  $tmp" | sha256sum -c -
  mv -f "$tmp" "$model"
  trap - EXIT INT TERM
fi
pi --version
llama-server --version
printf 'Offline Pi agent and Qwen model installed\n'
