#!/bin/sh
set -eu
cd "$(dirname "$0")"
docker build --target junit -t smart-home-junit .
docker run --rm --network none smart-home-junit
