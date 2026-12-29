$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path -Parent $PSScriptRoot
$source = Join-Path $taskRoot 'samsung_tv'
$target = Join-Path $taskRoot 'assets\tv'
New-Item -ItemType Directory -Path $target -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $taskRoot 'assets\branding\app_icon_all.png') -Destination (Join-Path $source 'icon.png')
$files = @('config.xml','index.html','style.css','platform.js','receiver.js','app.js','icon.png','README.tr.md','README.en.md','package.ps1','licenses') | ForEach-Object { Join-Path $source $_ }
$archivePath = Join-Path $target 'samsung-receiver.zip'
# Not Compress-Archive: Windows PowerShell 5.1 writes "licenses\..." entry names (see package_samsung_installer.ps1).
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
if (Test-Path -LiteralPath $archivePath) { Remove-Item -LiteralPath $archivePath -Force }
$zip = [System.IO.Compression.ZipFile]::Open($archivePath, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($file in $files) {
        foreach ($item in (Get-ChildItem -LiteralPath $file -File -Recurse)) {
            $name = $item.FullName.Substring($source.Length + 1).Replace('\', '/')
            [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $item.FullName, $name, [System.IO.Compression.CompressionLevel]::Optimal)
        }
    }
} finally { $zip.Dispose() }
Write-Output (Join-Path $target 'samsung-receiver.zip')
