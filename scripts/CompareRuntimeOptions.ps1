param(
    [Parameter(Mandatory)][string]$Baseline,
    [Parameter(Mandatory)][string]$Candidate
)

# Run from the repo root, passing the two extracted Lumen image directories.
$ErrorActionPreference = 'Stop'
$images = @{6=(Resolve-Path $Baseline).Path; 7=(Resolve-Path $Candidate).Path}
New-Item -ItemType Directory -Force target/compare | Out-Null
javac -encoding UTF-8 -cp "$($images[7])/app/*" -d target/compare scripts/MemoryComparison.java scripts/OverlayComparison.java scripts/SearchComparison.java
if ($LASTEXITCODE) { throw 'Benchmark compilation failed' }

foreach ($variant in 6,7,7,6) {
    $app = $images[$variant]
    $options = @('-Xms16m','-XX:MinHeapFreeRatio=10','-XX:MaxHeapFreeRatio=25','-Xmx3g')
    if ($variant -eq 7) {
        $options += @('-XX:CICompilerCount=2','-XX:ActiveProcessorCount=4','-XX:+UseSerialGC','-XX:TieredStopAtLevel=1')
    }
    $options += @('-cp',"target/compare;$app/app/*")
    $runtime = "$app/runtime/bin/java.exe"
    "Image $app"
    & $runtime @options OverlayComparison target/compare
    if ($LASTEXITCODE) { throw 'Layout comparison failed' }
    # The baseline image lacks java.management. Use the same JDK for both CPU counters.
    java @options SearchComparison 1000000 80
    if ($LASTEXITCODE) { throw 'CPU comparison failed' }
    & $runtime "-Didle=true" @options MemoryComparison
    if ($LASTEXITCODE) { throw 'Idle comparison failed' }
}
