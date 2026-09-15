$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path ([System.IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $out | Out-Null
try {
    & javac -encoding UTF-8 -d $out "$root/backend/src/main/java/com/smartphonestore/inventory/InventoryRules.java" "$root/backend/src/test/java/com/smartphonestore/inventory/DomainRuleChecks.java"
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
    & java -cp $out com.smartphonestore.inventory.DomainRuleChecks
    if ($LASTEXITCODE -ne 0) { throw 'Domain tests failed.' }
} finally { Remove-Item -Recurse -Force $out }
