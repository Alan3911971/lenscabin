@echo off
setlocal
set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot"
set "M2_HOME=C:\tools\apache-maven-3.9.5"
set "PATH=%M2_HOME%\bin;%JAVA_HOME%\bin;%PATH%"
set "MAVEN_OPTS=-Xmx2048m"

cd /d Z:\workspace-java\lenscabin-platform

echo ============================================
echo LensCabin Maven Build (skip clean)
echo ============================================
echo JAVA_HOME=%JAVA_HOME%
echo.

rem Try to delete target manually first
rmdir /s /q mod-admin\target 2>nul

mvn package -DskipTests -Pprod -pl mod-common,mod-saas-core,mod-admin -am -Dmaven.clean.failOnError=false
set BUILD_RESULT=%ERRORLEVEL%

echo.
echo ============================================
echo Build exit code: %BUILD_RESULT%
echo ============================================
if %BUILD_RESULT% EQU 0 (
    echo SUCCESS! JARs built.
    dir /b mod-admin\target\*.jar 2>nul
    dir /b mod-common\target\*.jar 2>nul
    dir /b mod-saas-core\target\*.jar 2>nul
)
exit /b %BUILD_RESULT%
