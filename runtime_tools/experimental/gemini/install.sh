#!/bin/sh
# Prototype only: standalone Google Gemini CLI in the Alpine guest.
# This is not connected to the app's installer/UI or its chat backend yet.
set -eu
export PATH="/usr/local/bin:/usr/bin:/bin:/sbin"
/sbin/apk add --no-cache nodejs npm ca-certificates git
npm install --global '@google/gemini-cli@0.71.1'
version="$(gemini --version)"
case "$version" in
  0.71.1*) printf 'Gemini CLI installed: %s\n' "$version" ;;
  *) printf 'Unexpected Gemini CLI version: %s\n' "$version" >&2; exit 1 ;;
esac
