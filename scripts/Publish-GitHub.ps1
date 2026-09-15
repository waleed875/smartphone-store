[CmdletBinding()]
param([ValidatePattern('^[A-Za-z0-9_.-]+$')][string]$RepositoryName = 'smartphone-store-accounting')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
function Run-Native([string]$Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed. No force push or destructive retry was performed." }
}
foreach ($tool in @('git','gh')) {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) { throw "Install $tool before running this script. See docs/GITHUB_SETUP.md." }
}
Push-Location $root
try {
    Run-Native 'gh' @('auth','status')
    $owner = (& gh api user --jq '.login').Trim()
    if ($LASTEXITCODE -ne 0 -or -not $owner) { throw 'Could not identify your signed-in GitHub account.' }
    $full = "$owner/$RepositoryName"
    if (Test-Path '.git') { throw 'This folder already has Git history. Use the existing repository workflow; this script only publishes a NEW repository.' }
    # Checking for an existing repository is non-destructive. A later create failure also aborts.
    & gh repo view $full --json name 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) { throw "Repository $full already exists. It has NOT been modified. Choose a new name or use a review branch manually." }
    $name = & git config user.name
    $email = & git config user.email
    if (-not $name -or -not $email) { throw 'Configure git user.name and user.email, then rerun this script. No repository was created.' }
    Run-Native 'git' @('init','-b','main')
    # Stage only intended source directories. Never stage a root .env or database backup.
    Run-Native 'git' @('add','--','.gitignore','.gitattributes','.github','backend','frontend','desktop','scripts','docs','README.md','PROJECT_STATUS.md','compose.dev.yml')
    $staged = & git diff --cached --name-only
    foreach ($path in $staged) {
        if ($path -match '(^|/)(node_modules|target|dist|logs|backups)/|(^|/)\.env($|\.)|\.(backup|dump|p12|pfx|key|pem)$') { throw "Sensitive or generated path staged: $path. Publication stopped." }
    }
    Write-Host "Review staged files for secrets before publishing to the PRIVATE repository $full :"
    & git diff --cached --stat
    $confirm = Read-Host 'Type PUBLISH to create the private repository and push these files'
    if ($confirm -cne 'PUBLISH') { throw 'Cancelled before repository creation. Local staged files remain for your review.' }
    Run-Native 'git' @('commit','-m','feat: foundation and catalog inventory phase 2')
    Run-Native 'gh' @('repo','create',$full,'--private','--source=.','--remote=origin','--push','--description','Arabic local-first smartphone store accounting - development')
    Write-Host "Published. Check the Actions tab for REAL build and test results."
    Run-Native 'gh' @('repo','view',$full,'--json','url','--jq','.url')
} finally { Pop-Location }
