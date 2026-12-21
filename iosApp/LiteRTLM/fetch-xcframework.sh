#!/bin/sh
# CLiteRTLM.xcframework(약 100MB)는 저장소에 넣지 않는다. 저장소를 새로 받은 컴퓨터에서는 이 스크립트를 한 번 돌린다.
#   sh iosApp/LiteRTLM/fetch-xcframework.sh
# 받는 중에 끊기면 다시 돌리면 이어서 받는다. 체크섬은 공식 Package.swift(v0.21.0)에 적힌 값이다.
set -e
cd "$(dirname "$0")"
VERSION=0.21.0
SHA256=1bc82b9f478bd4dff4435adf8c23ebf499aa1891c44240a79476b916c7fa5ec5
URL="https://github.com/google-ai-edge/LiteRT-LM/releases/download/v$VERSION/CLiteRTLM.xcframework.zip"

curl -L --fail --retry 5 -C - -o CLiteRTLM.xcframework.zip "$URL"
echo "$SHA256  CLiteRTLM.xcframework.zip" | shasum -a 256 -c -
rm -rf CLiteRTLM.xcframework
unzip -q CLiteRTLM.xcframework.zip
rm CLiteRTLM.xcframework.zip
echo "CLiteRTLM.xcframework ready"
