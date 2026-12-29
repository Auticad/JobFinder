# Mette sul Desktop l'icona che avvia tutto. Si esegue una volta sola; ripeterlo aggiorna l'icona.
$ErrorActionPreference = 'Stop'
$desktop = [Environment]::GetFolderPath('Desktop')
$link = (New-Object -ComObject WScript.Shell).CreateShortcut((Join-Path $desktop 'JobFinder.lnk'))
$link.TargetPath = "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe"
$link.Arguments = "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$(Join-Path $PSScriptRoot 'avvia-app.ps1')`""
$link.WorkingDirectory = Split-Path $PSScriptRoot -Parent
$link.IconLocation = "$(Join-Path $PSScriptRoot 'jobfinder.ico'),0"
$link.WindowStyle = 7
$link.Description = 'Avvia JobFinder e lo spegne quando chiudi la finestra'
$link.Save()
Write-Host "Icona creata: $(Join-Path $desktop 'JobFinder.lnk')"
