param(
    [Parameter(Mandatory)][string]$Phase6,
    [Parameter(Mandatory)][string]$Phase7
)

# Run from the repo root, passing the two extracted Lumen image directories.
$ErrorActionPreference = 'Stop'
$images = @{6=(Resolve-Path $Phase6).Path; 7=(Resolve-Path $Phase7).Path}
New-Item -ItemType Directory -Force target/compare | Out-Null
javac -encoding UTF-8 -cp "$($images[7])/app/*" -d target/compare scripts/MemoryComparison.java scripts/OverlayComparison.java scripts/SearchComparison.java
if ($LASTEXITCODE) { throw 'Benchmark compilation failed' }

foreach ($phase in 6,7,7,6) {
    $app = $images[$phase]
    $options = @('-Xms16m','-XX:MinHeapFreeRatio=10','-XX:MaxHeapFreeRatio=25','-Xmx3g')
    if ($phase -eq 7) {
        $options += @('-XX:CICompilerCount=2','-XX:ActiveProcessorCount=4','-XX:+UseSerialGC','-XX:TieredStopAtLevel=1')
    }
    $options += @('-cp',"target/compare;$app/app/*")
    $runtime = "$app/runtime/bin/java.exe"
    "Phase $phase"
    & $runtime @options OverlayComparison target/compare
    if ($LASTEXITCODE) { throw 'Layout comparison failed' }
    # The Phase 6 image lacks java.management. Use the same JDK for both CPU counters.
    java @options SearchComparison 1000000 80
    if ($LASTEXITCODE) { throw 'CPU comparison failed' }
    & $runtime "-Didle=true" @options MemoryComparison
    if ($LASTEXITCODE) { throw 'Idle comparison failed' }
}
