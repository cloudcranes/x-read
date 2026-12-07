# 协作规则

## 发版

发一次版本＝四件事一起做完，缺一件都算没发：

1. **版本号**：`android/app/build.gradle` 的 `versionCode` 加一、`versionName` 换成新版本（形如 `4.1.0-standalone`）。同一版本号内可以继续提交修复，对外发布必须换新号。
2. **文档**：`README.md` 的版本行，`docs/ANDROID-STANDALONE.md` 头部版本句 + 对应版本的章节与体积表。
3. **提交并推送**：`git push origin main`。
4. **打 tag 并推送**：`git tag -a v4.1.0 -m "拾页 4.1.0" && git push origin v4.1.0`。tag 名是去掉 `-standalone` 的版本号，必须打在包含上面版本号改动的提交上。

为什么要第 4 步：CI 只在 `v*` tag 上出签名 release 包并生成 `update.json`（`.github/workflows/android.yml:8`、`:117-163`），不推 tag 就没有热更新清单，应用内更新永远看不到新版本。已推送的 tag 不移动、不删除；发错了就升 `versionCode` 打新 tag。

验证：`git ls-remote --tags origin` 能看到新 tag，GitHub Actions 上对应 run 绿，Release 里有 `x-read-standalone.apk` 与 `update.json`。

## 构建

本机（无 Docker）：`GRADLE_USER_HOME` 必须指到可写目录（默认 home 不可写）。

**`/tmp` 会被清空，AGENTS.md 里原来写的 `/tmp/jdk-21.0.13+9` 已失效，`/tmp/android-sdk` 也可能被清空。** 工具链不在了就按下面重建（两条镜像都实测可用）：

```bash
# 1) JDK 17（项目 compileSdk 34 / jvmTarget 17，AGP 8.4.0 + Gradle 8.7）
#    清华 Adoptium 镜像，约 87 MB/s
curl -fL -o /tmp/jdk17.tar.gz \
  https://mirrors.tuna.tsinghua.edu.cn/Adoptium/17/jdk/x64/linux/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz
mkdir -p /tmp/jdk17-real && tar -xzf /tmp/jdk17.tar.gz -C /tmp/jdk17-real --strip-components=1

# 2) Android SDK（腾讯镜像；dl.google.com 断点续传会得到坏 zip，别用）
curl -fL -o /tmp/cmdtools.zip \
  https://mirrors.cloud.tencent.com/AndroidSDK/commandlinetools-linux-11076708_latest.zip
unzip -q -t /tmp/cmdtools.zip && mkdir -p /tmp/android-sdk/cmdline-tools
unzip -q /tmp/cmdtools.zip -d /tmp/android-sdk/cmdline-tools && mv /tmp/android-sdk/cmdline-tools/cmdline-tools /tmp/android-sdk/cmdline-tools/latest
yes | /tmp/android-sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=/tmp/android-sdk --licenses
/tmp/android-sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=/tmp/android-sdk \
  "platform-tools" "platforms;android-34" "build-tools;34.0.0"
```

**必须带 offsite init 脚本**：仓库所在 btrfs 挂载带 `trimacl`，Gradle 写完输出读不回来，直接 `./gradlew` 会报 `Cannot access output property 'outputDir' ... unreadable inputs or outputs`。`/vol1/@appshare/Harness/xread-build/init-offsite.gradle` 把 `buildDirectory` 重定向到 `/vol1/@appshare/Harness/xread-build/out`，配合 `--project-cache-dir` 与 `--no-build-cache` 一起用（Gradle 8.7 dist 与依赖缓存都在 `GRADLE_USER_HOME` 里，可以 `--offline`）。

```bash
cd android && export JAVA_HOME=/tmp/jdk17-real ANDROID_HOME=/tmp/android-sdk \
  GRADLE_USER_HOME=/vol1/@appshare/Harness/.gradle
./gradlew --offline \
  -I /vol1/@appshare/Harness/xread-build/init-offsite.gradle \
  --project-cache-dir /vol1/@appshare/Harness/xread-build/project-cache \
  --no-daemon --no-build-cache \
  :app:testDebugUnitTest :app:compileDebugKotlin
```

`:app:assembleDebug` 同理，产物在 `/vol1/@appshare/Harness/xread-build/out/app/outputs/apk/debug/app-debug.apk`（debug 包 applicationId 带 `.debug` 后缀，与正式包数据隔离）。

签名包走 `scripts/build_apk.sh`（需要 Docker 与 `XREAD_KEYSTORE_PASS`），不在本机跑。
