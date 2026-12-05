$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$repoDirectory = Split-Path -Parent $PSScriptRoot
$outputPath = Join-Path $repoDirectory 'target/earthquake-cloud-run-malatya.zip'
$buildInputs = @('Dockerfile', '.dockerignore', 'pom.xml', 'mvnw',
    '.mvn/wrapper/maven-wrapper.properties', 'deploy/cloud-run.env.yaml')
$buildInputs += @(git -C $repoDirectory ls-files --cached --others --exclude-standard -- src)
if ($LASTEXITCODE -ne 0) { throw 'Could not list source files.' }
$entries = @($buildInputs | Sort-Object -Unique | ForEach-Object {
    [pscustomobject]@{ Source = $_; Entry = $_ }
})
$entries += [pscustomobject]@{ Source = 'scripts/cloud-shell-build-push.sh'; Entry = 'build-and-push.sh' }

foreach ($item in $entries) {
    if ($item.Source -match '(^|/)(\.env|credentials|secrets)(/|$)|\.(key|pem|p12|jks)$') {
        throw "Credential path is not allowed: $($item.Source)"
    }
    $text = [IO.File]::ReadAllText((Join-Path $repoDirectory $item.Source))
    if ($text -match '\b[0-9]{6,}:[A-Za-z0-9_-]{30,}\b|-----BEGIN (RSA |EC )?PRIVATE KEY-----|"type"\s*:\s*"service_account"') {
        throw "Credential-like content found in build input: $($item.Source)"
    }
}

[IO.Directory]::CreateDirectory((Split-Path -Parent $outputPath)) | Out-Null
$stream = [IO.File]::Open($outputPath, [IO.FileMode]::Create)
$archive = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Create)
try {
    $manifest = foreach ($item in $entries) {
        $sourcePath = Join-Path $repoDirectory $item.Source
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $archive, $sourcePath, ('earthquake-cloud-run/' + $item.Entry),
            [IO.Compression.CompressionLevel]::Optimal) | Out-Null
        (Get-FileHash -LiteralPath $sourcePath -Algorithm SHA256).Hash.ToLowerInvariant() + '  ' + $item.Entry
    }
    $manifestEntry = $archive.CreateEntry('earthquake-cloud-run/BUILD_MANIFEST.sha256')
    $writer = [IO.StreamWriter]::new($manifestEntry.Open(), [Text.UTF8Encoding]::new($false))
    try { $writer.Write(($manifest -join "`n") + "`n") } finally { $writer.Dispose() }
} finally {
    $archive.Dispose()
    $stream.Dispose()
}
Write-Output "Bundle: $outputPath"
Write-Output ('Inputs: ' + $entries.Count)
Write-Output ('SHA256: ' + (Get-FileHash -LiteralPath $outputPath -Algorithm SHA256).Hash)
