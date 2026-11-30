# 本地构建环境注入（Windows PowerShell）
# 用法：. .\scripts\mvn-env.ps1
#
# 背景：
# 1) 系统默认 java 是 11，必须显式切到 JDK 21（AGENTS.md 版本锁定）。
# 2) 全局 settings.xml 把本地仓库指向 D:\JAVA（沙箱外不可写），这里用工作区内仓库覆盖。
# 3) wrapper 的发行版缓存同样放到工作区，避免写用户目录失败。
# 以上路径为本机环境事实，见 docs/00-environment.md；CI 上不需要这些覆盖。

$JdkHome = 'D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1'
$MavenBin = 'D:\JAVA\apache-maven-3.9.9\bin'

$env:JAVA_HOME = $JdkHome
$env:Path = "$JdkHome\bin;$MavenBin;$env:Path"

# 工作区短路径（原始路径含空格，Maven 参数会被空格截断）
$WorkspaceShort = 'C:\Users\byp\Desktop\CAMPUS~1'
$env:MAVEN_USER_HOME = "$WorkspaceShort\.mvn-home"
# mvnw.cmd 把 MAVEN_OPTS 传给 wrapper JVM，Maven 在同 JVM 内启动，system property 生效
$env:MAVEN_OPTS = "-Dmaven.repo.local=$WorkspaceShort\.m2repo"

Write-Host "[mvn-env] JAVA_HOME=$env:JAVA_HOME"
Write-Host "[mvn-env] MAVEN_USER_HOME=$env:MAVEN_USER_HOME"
Write-Host "[mvn-env] MAVEN_OPTS=$env:MAVEN_OPTS"
