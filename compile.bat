@echo off
echo.
echo   compiling Online Auction System...
echo   ----------------------------------
echo.

if not exist "out" mkdir out

javac -encoding UTF-8 -d out src\common\*.java src\server\*.java src\client\*.java

if %ERRORLEVEL% EQU 0 (
    echo   Compilation successful! Output in /out directory.
    echo.
) else (
    echo   Compilation failed! Check errors above.
    echo.
)
pause
