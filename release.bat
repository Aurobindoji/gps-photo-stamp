@rem Makes a release: see scripts\release.ps1. All on one line, because the update of main may replace this very file.
@powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\release.ps1" %* & pause & exit /b
