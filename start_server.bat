@echo off
chcp 65001 >nul 2>&1
echo.
echo   Starting Auction Server...
echo   --------------------------
echo.
java -Dfile.encoding=UTF-8 -cp out server.AuctionServer
pause
