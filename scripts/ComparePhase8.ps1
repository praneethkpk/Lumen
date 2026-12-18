param(
    [Alias("Phase7")][Parameter(Mandatory)][string]$Baseline,
    [Alias("Phase8")][Parameter(Mandatory)][string]$Candidate
)

# Use identical harnesses with the options from each image. Run from the repo root.
$ErrorActionPreference = 'Stop'
$images = @{7=(Resolve-Path $Baseline).Path; 8=(Resolve-Path $Candidate).Path}
New-Item -ItemType Directory -Force target/compare | Out-Null
javac -encoding UTF-8 -cp "$($images[8])/app/*" -d target/compare scripts/MemoryComparison.java scripts/OverlayComparison.java scripts/SearchComparison.java
if ($LASTEXITCODE) { throw 'Benchmark compilation failed' }
foreach ($phase in 7,8,8,7) {
    $app = $images[$phase]
    $options = @(Get-Content "$app/app/Lumen.cfg" | Where-Object {
        $_ -match '^java-options=-(Xms|XX:|Dprism\.)' -and $_ -notmatch 'SharedArchiveFile'
    } | ForEach-Object { $_.Substring(13) })
    $options += @('-Xmx3g','-cp',"target/compare;$app/app/*")
    $runtime = "$app/runtime/bin/java.exe"
    if ($phase -eq 7) { "Baseline $app" } else { "Candidate $app" }
    & $runtime @options OverlayComparison target/compare
    if ($LASTEXITCODE) { throw 'Layout comparison failed' }
    java @options SearchComparison 1000000 400 | Select-String 'CPU|entries' | ForEach-Object Line
    if ($LASTEXITCODE) { throw 'CPU comparison failed' }
    java '-Ddistinct=true' @options SearchComparison 120000 6 | Select-String 'CPU|entries' | ForEach-Object Line
    if ($LASTEXITCODE) { throw 'Distinct query comparison failed' }
    & $runtime "-Didle=true" @options MemoryComparison
    if ($LASTEXITCODE) { throw "Idle comparison failed for $app (exit $LASTEXITCODE)" }
}
