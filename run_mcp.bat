@echo off
chcp 65001 >nul
cd /d "%~dp0"

set /p MCP_CP=<idea_cp.txt
set CP=target/classes;%MCP_CP%

echo === 运行 AgentScope 接入 MCP Server 示例 ===
java -cp "%CP%" org.example.agent.McpIntegrationDemo
echo.
pause
