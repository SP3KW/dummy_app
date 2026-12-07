param([Parameter(Mandatory)][string]$War,
      [Parameter(Mandatory)][string]$ReleaseFile,
      [string]$Destination = 'C:\Users\PC\Documents\Codex\Dummy_App')
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$version = [IO.File]::ReadAllText((Resolve-Path $ReleaseFile))
if ($version -cnotmatch '\A[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}(\r?\n)?\z') { throw 'Invalid release file' }
$version = $version.TrimEnd()
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $War))
try {
    $reader = [IO.StreamReader]::new($archive.GetEntry('WEB-INF/classes/release.txt').Open())
    try { if ($reader.ReadToEnd().TrimEnd() -cne $version) { throw 'WAR and release file differ' } }
    finally { $reader.Dispose() }
} finally { $archive.Dispose() }
$dir = Join-Path $Destination $version
foreach ($p in $Destination,$dir) {
    if ((Test-Path -LiteralPath $p) -and ((Get-Item -LiteralPath $p).Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw "Unexpected link at $p" }
}
[IO.Directory]::CreateDirectory($dir) | Out-Null
$out = Join-Path $dir 'dummy-app.war'
$hash = (Get-FileHash -LiteralPath $War).Hash
if (!(Test-Path -LiteralPath $out)) { [IO.File]::Copy((Resolve-Path $War),$out,$false) }
if ((Get-FileHash -LiteralPath $out).Hash -ne $hash) { throw 'Version already exists with different bytes, or copy failed' }
Write-Output "$out SHA256 $hash"
