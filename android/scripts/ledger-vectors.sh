#!/bin/bash
# Runs the iPhone app's ledger (Barte/Core/Models/Ledger.swift) on random groups and stores inputs and
# results. LedgerVectorsTest checks that the Kotlin ledger gives exactly the same answers.
# Run it again after changing Ledger.swift. Needs Xcode's swiftc.
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
swiftc -O -o "$tmp/vectors" ../Barte/Core/Models/Ledger.swift scripts/ledger-vectors/main.swift
mkdir -p app/src/test/resources
"$tmp/vectors" > app/src/test/resources/ledger-vectors.txt
wc -l app/src/test/resources/ledger-vectors.txt
