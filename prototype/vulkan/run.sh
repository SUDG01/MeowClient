#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")"
case "$(uname -s)" in
    MINGW*|MSYS*) ;;
    *) echo 'This prototype launcher targets Windows x64 via Git Bash.' >&2; exit 1 ;;
esac
jdk=${JAVA_HOME:+$(cygpath -u "$JAVA_HOME")/bin/}
version=3.3.6
output=../../out/vulkan-prototype
deps=$output/lwjgl-$version
mkdir -p "$deps" "$output/classes"
fetch() {
    local module=$1 suffix=${2:-} file=$1-$version${2:-}.jar
    if [[ ! -s "$deps/$file" ]]; then
        curl -fsSL --retry 2 -o "$deps/$file.part" "https://repo.maven.apache.org/maven2/org/lwjgl/$module/$version/$file"
        mv -- "$deps/$file.part" "$deps/$file"
    fi
}
for module in lwjgl lwjgl-glfw lwjgl-shaderc lwjgl-vulkan; do fetch "$module"; done
for module in lwjgl lwjgl-glfw lwjgl-shaderc; do fetch "$module" -natives-windows; done
classpath=$(cygpath -am "$deps")'/*'
"${jdk}javac.exe" -encoding UTF-8 -source 8 -target 8 -cp "$classpath" -d "$output/classes" \
    ../../src/cn/sux1ng/client/render/ui/*.java src/*.java
"${jdk}java.exe" -Dorg.lwjgl.system.stackSize=512 -cp "$(cygpath -am "$output/classes");$classpath" VulkanUiShowcase "$@"
