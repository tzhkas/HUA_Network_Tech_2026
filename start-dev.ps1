# Start both LEGOSYNC Java Server and Vite Frontend (Windows)
$ErrorActionPreference = "Stop"

if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
}
$env:PATH = "C:\Program Files\nodejs;" + $env:PATH

$mvn = if (Get-Command mvn -ErrorAction SilentlyContinue) {
    "mvn"
} else {
    $wrapperMvn = Get-ChildItem "$env:USERPROFILE\.m2\wrapper\dists" -Recurse -Filter "mvn.cmd" -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName
    if ($wrapperMvn) { $wrapperMvn } else { "mvn" }
}

Write-Host "Starting LEGOSYNC Java Server (TCP 9000 | UDP 9001 | HTTP 8080)..." -ForegroundColor Cyan
Start-Process powershell -ArgumentList "-NoExit", "-Command", "`$env:JAVA_HOME='$env:JAVA_HOME'; & '$mvn' -q compile exec:java '-Dexec.mainClass=gr.hua.lego.Main' '-Dexec.args=server'"

Write-Host "Starting Vite Frontend (HTTP 5173 --host)..." -ForegroundColor Green
Start-Process powershell -ArgumentList "-NoExit", "-Command", "`$env:PATH='C:\Program Files\nodejs;' + `$env:PATH; Set-Location '$PSScriptRoot\frontend'; npm run dev -- --host"
