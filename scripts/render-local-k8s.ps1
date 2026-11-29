param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot/..").Path,
    [ValidateSet("DockerDesktop", "Native")]
    [string]$PathStyle = $(if ($IsWindows -or $env:OS -eq "Windows_NT") { "DockerDesktop" } else { "Native" }),
    [switch]$PathsOnly
)

$ErrorActionPreference = "Stop"
$resolvedWorkspace = (Resolve-Path -LiteralPath $WorkspaceRoot).Path.Replace('\', '/').TrimEnd('/')
foreach ($directory in @('backend', 'frontend', 'ml-service')) {
    if (-not (Test-Path -LiteralPath "$resolvedWorkspace/$directory" -PathType Container)) {
        throw "Workspace is missing $directory`: $resolvedWorkspace"
    }
}
$hostRoot = $resolvedWorkspace
if ($PathStyle -eq "DockerDesktop") {
    if ($resolvedWorkspace -notmatch '^([A-Za-z]):/(.+)$') {
        throw "DockerDesktop paths require an absolute Windows drive path"
    }
    $hostRoot = "/run/desktop/mnt/host/$($Matches[1].ToLowerInvariant())/$($Matches[2])"
}
$paths = [ordered]@{
    '__VOLT_BACKEND_WORKSPACE__' = "$hostRoot/backend"
    '__VOLT_FRONTEND_WORKSPACE__' = "$hostRoot/frontend"
    '__VOLT_ML_WORKSPACE__' = "$hostRoot/ml-service"
}
if ($PathsOnly) {
    $paths | ConvertTo-Json -Compress
    return
}
$rendered = & kubectl kustomize "$resolvedWorkspace/deploy/k8s/overlays/local"
if ($LASTEXITCODE -ne 0) { throw "Kustomize rendering failed" }
$manifest = $rendered -join "`n"
foreach ($entry in $paths.GetEnumerator()) {
    $quotedPath = ConvertTo-Json -InputObject $entry.Value -Compress
    $pattern = '(?m)^(\s*path:\s*)["' + "'" + ']?' + [regex]::Escape($entry.Key) + '["' + "'" + ']?\s*$'
    $manifest = [regex]::Replace($manifest, $pattern, [System.Text.RegularExpressions.MatchEvaluator]{
        param($match)
        $match.Groups[1].Value + $quotedPath
    })
}
if ($manifest.Contains('__VOLT_')) { throw "Unresolved workspace placeholder in manifest" }
Write-Output $manifest
