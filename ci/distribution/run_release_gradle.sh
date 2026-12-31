#!/usr/bin/env bash
# 仅在发行作业调用，不把托管机器的预算写入项目 gradle.properties。
set -u

options=(
    --stacktrace --no-daemon --no-parallel --max-workers=2
    '-Dorg.gradle.jvmargs=-Xmx6144m -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8'
    -Pkotlin.compiler.execution.strategy=in-process
)

# 采样只需要系统指标，不继承签名环境，退出时不改变 Gradle 的结果。
env -i PATH="$PATH" python3 -u ci/distribution/release_resources.py &
monitor=$!
stop_monitor() {
    kill "$monitor" 2>/dev/null || :
    wait "$monitor" 2>/dev/null || :
}
trap stop_monitor EXIT

case "$1" in
    :app:verifyCiPreviewRelease|:app:bundleRelease)
        # 用独立进程先完成 Lint，释放分析堆后再进入 DEX；保留原任务图和全部校验。
        echo '[release-gradle] :app:lintVitalRelease'
        ./gradlew :app:lintVitalRelease "${options[@]}" || exit $?
        ;;
esac

echo "[release-gradle] $1"
./gradlew "$@" "${options[@]}"
