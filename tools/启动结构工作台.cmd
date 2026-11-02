@echo off
python "%~dp0structures\workbench\launch.py" %*
if errorlevel 1 pause
