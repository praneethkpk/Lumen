param(
    [Parameter(Mandatory)][string]$Baseline,
    [Parameter(Mandatory)][string]$Candidate,
    [ValidateRange(1,20)][int]$Rounds = 2
)

# One fresh process per wake. Chrome repeats a warmup query, Firefox and Notepad are cold.
# Use the same harness and runtime for both images. Run after packaging stops.
$ErrorActionPreference = 'Stop'
$images = @{Baseline=(Resolve-Path $Baseline).Path; Candidate=(Resolve-Path $Candidate).Path}
$runtime = "$($images.Candidate)/runtime/bin/java.exe"
$classes = Join-Path $PWD 'target/wake-comparison'
New-Item -ItemType Directory -Force $classes | Out-Null
javac -encoding UTF-8 -cp "$($images.Candidate)/app/*" -d $classes scripts/MemoryComparison.java scripts/OverlayComparison.java
if ($LASTEXITCODE) { throw 'Could not compile wake benchmarks' }

for ($round = 0; $round -lt $Rounds; $round++) {
    $order = @('Baseline','Candidate')
    if ($round % 2) { [array]::Reverse($order) }
    foreach ($query in 'chrome','firefox','notepad') {
        foreach ($version in $order) {
            $app = $images[$version]
            $options = @(Get-Content "$app/app/Lumen.cfg" | Where-Object {
                $_ -match '^java-options=-(Xms|XX:|Dprism\.)' -and $_ -notmatch 'SharedArchiveFile'
            } | ForEach-Object { $_.Substring(13) })
            $options += @('-cp',"$classes;$app/app/*")
            "$version $query round $($round+1)"
            & $runtime @options "-Dwake.query=$query" '-Dmetadata=true' '-Didle=true' MemoryComparison
            if ($LASTEXITCODE) { throw "Idle comparison failed for $version $query" }
            & $runtime @options OverlayComparison $classes
            if ($LASTEXITCODE) { throw "Warm comparison failed for $version" }
        }
        [array]::Reverse($order)
    }
}
