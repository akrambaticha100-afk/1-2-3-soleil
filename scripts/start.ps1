param(
    [int]$Port = 8080,
    [switch]$TestOnly
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $RepoRoot

Write-Host "==> [1/3] Compiling Java 25 Backend & Console Edition..." -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path "backend\out\classes" | Out-Null
$javaFiles = Get-ChildItem -Path "backend\src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d "backend\out\classes" $javaFiles
javac -encoding UTF-8 -d "backend\out\classes" "SudokuConsole.java"

Write-Host "==> [2/3] Running Java Backend Test Suite..." -ForegroundColor Cyan
java -cp "backend\out\classes" com.soleil.BackendTestRunner

if ($TestOnly) {
    Write-Host "All tests passed." -ForegroundColor Green
    exit 0
}

if (-not (Test-Path "frontend\dist\index.html")) {
    Write-Host "==> [3/3] Building React TypeScript Frontend..." -ForegroundColor Cyan
    Push-Location "frontend"
    npm.cmd install
    npm.cmd run build
    Pop-Location
}

Write-Host "==> Starting 1, 2, 3, Soleil ! Full-Stack Server on http://localhost:$Port ..." -ForegroundColor Green
java -cp "backend\out\classes" com.soleil.SoleilServerMain --port $Port --static "frontend\dist" --data "backend\data\leaderboard.json"
