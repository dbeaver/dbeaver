@echo off
setlocal DisableDelayedExpansion

for %%D in ("%~dp0..") do set "projectDir=%%~fD"
for %%D in ("%projectDir%\..") do set "workspaceDir=%%~fD"
for %%D in ("%projectDir%") do set "visitedDependency.%%~nxD=1"

where git >nul 2>&1
if errorlevel 1 (
    >&2 echo Error: Git is required but not installed
    exit /b 1
)

call :cloneDependencies "%projectDir%"
if errorlevel 1 goto exitWithStatus

call "%workspaceDir%\dbeaver-common\mvnw.cmd" clean package -Pproduct-dbeaver-ce,product-dbeaver-eclipse-ce,appstore,eclipse-babel -T 1C -f "%projectDir%\product\aggregate"
exit /b %errorlevel%

:cloneDependencies
if not exist "%~1\project.deps" exit /b 0
for /f "usebackq eol=# tokens=1" %%D in ("%~1\project.deps") do (
    call :ensureDependency "%%D"
    if errorlevel 1 goto exitWithStatus
)
exit /b 0

:ensureDependency
if defined visitedDependency.%~1 exit /b 0
set "visitedDependency.%~1=1"
set "dependencyDir=%workspaceDir%\%~1"

if exist "%dependencyDir%\.git" (
    git -C "%dependencyDir%" rev-parse --is-inside-work-tree >nul 2>&1
    if not errorlevel 1 goto readDependency
)

echo Cloning %~1 repository...
set "dependencyUrl=https://github.com/dbeaver/%~1.git"
if /i "%~1"=="datadam-api" (
    if defined DATADAM_API_REF (
        git clone --depth 1 --branch "%DATADAM_API_REF%" "%dependencyUrl%" "%dependencyDir%"
    ) else (
        git clone --depth 1 "%dependencyUrl%" "%dependencyDir%"
    )
) else (
    git clone "%dependencyUrl%" "%dependencyDir%"
)
if errorlevel 1 goto exitWithStatus

:readDependency
call :cloneDependencies "%dependencyDir%"

:exitWithStatus
exit /b %errorlevel%
