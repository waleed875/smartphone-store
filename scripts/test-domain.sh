#!/usr/bin/env sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -encoding UTF-8 -d "$OUT" "$ROOT/backend/src/main/java/com/smartphonestore/inventory/InventoryRules.java" "$ROOT/backend/src/test/java/com/smartphonestore/inventory/DomainRuleChecks.java"
java -cp "$OUT" com.smartphonestore.inventory.DomainRuleChecks
