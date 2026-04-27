@echo off
chcp 65001 >nul 2>&1
echo.
echo   Starting Auction GUI Client...
echo   -------------------------------
echo.
java -Dfile.encoding=UTF-8 -cp out client.AuctionGUI
pause
