param(
    [Parameter(Mandatory)][string]$Baseline,
    [Parameter(Mandatory)][string]$Candidate,
    [ValidateRange(1,20)][int]$Rounds = 2,
    [ValidateRange(0,1000)][int]$Cycles = 0
)

# With -Cycles 100, measure repeated uncached wakes per image in one JVM per round.
# Otherwise use one fresh process per wake. Chrome repeats a warmup query, Firefox and Notepad are cold.
# Use the same harness and runtime for both images. Run after packaging stops.
$ErrorActionPreference = 'Stop'
$images = @{Baseline=(Resolve-Path $Baseline).Path; Candidate=(Resolve-Path $Candidate).Path}
$runtime = "$($images.Candidate)/runtime/bin/java.exe"
$classes = Join-Path $PWD 'target/wake-comparison'
New-Item -ItemType Directory -Force $classes | Out-Null
javac -encoding UTF-8 -cp "$($images.Candidate)/app/*" -d $classes scripts/MemoryComparison.java scripts/OverlayComparison.java
if ($LASTEXITCODE) { throw 'Could not compile wake benchmarks' }

function Get-ImageOptions([string]$app) {
    $options = @(Get-Content "$app/app/Lumen.cfg" | Where-Object {
        $_ -match '^java-options=-(Xms|XX:|Dprism\.)' -and $_ -notmatch 'SharedArchiveFile'
    } | ForEach-Object { $_.Substring(13) })
    $options += @('-cp',"$classes;$app/app/*")
    return $options
}

for ($round = 0; $round -lt $Rounds; $round++) {
    $order = @('Baseline','Candidate')
    if ($round % 2) { [array]::Reverse($order) }
    if ($Cycles) {
        foreach ($version in $order) {
            "$version repeated wake round $($round+1)"
            $options = Get-ImageOptions $images[$version]
            $latencies = @()
            $memory = @()
            & $runtime @options '-Dmetadata=true' MemoryComparison 120000 $Cycles | ForEach-Object {
                $_
                if ($_ -match 'field to layout ([0-9.,]+) ms') {
                    $latencies += [double]($Matches[1] -replace ',', '.')
                }
                if ($_ -match 'Total private ([0-9.,]+) MiB') {
                    $memory += [double]($Matches[1] -replace ',', '.') * 1.048576
                }
            }
            if ($LASTEXITCODE -or $latencies.Count -ne $Cycles -or $memory.Count -ne $Cycles) {
                throw "Incomplete repeated wake comparison for $version"
            }
            $sorted = @($latencies | Sort-Object)
            $p95 = $sorted[[int][Math]::Ceiling(0.95 * $Cycles) - 1]
            $peak = ($memory | Measure-Object -Maximum).Maximum
            "$version $Cycles wakes, p95 $p95 ms, max sampled private $([Math]::Round($peak, 2)) MB"
        }
        continue
    }
    foreach ($query in 'chrome','firefox','notepad') {
        foreach ($version in $order) {
            $options = Get-ImageOptions $images[$version]
            "$version $query round $($round+1)"
            & $runtime @options "-Dwake.query=$query" '-Dmetadata=true' '-Didle=true' MemoryComparison
            if ($LASTEXITCODE) { throw "Idle comparison failed for $version $query" }
            & $runtime @options OverlayComparison $classes
            if ($LASTEXITCODE) { throw "Warm comparison failed for $version" }
        }
        [array]::Reverse($order)
    }
}
