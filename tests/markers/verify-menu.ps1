param([Parameter(Mandatory)][string]$Scratch)
$ErrorActionPreference = 'Stop'
$root = "$env:USERPROFILE/.gradle/caches/modules-2/files-2.1"
$dependencies = @('kotlin-compiler-embeddable-2.4.21.jar','kotlin-build-tools-api-2.4.21.jar','kotlin-stdlib-2.4.21.jar','kotlin-reflect-1.6.10.jar','kotlin-script-runtime-2.4.21.jar','kotlin-daemon-embeddable-2.4.21.jar','kotlinx-coroutines-core-jvm-1.8.0.jar','annotations-23.0.0.jar')
$found = @{}
foreach ($name in $dependencies) {
    $found[$name] = rg --files $root -g $name | Select-Object -First 1
    if (!$found[$name]) { throw "Missing cached artifact $name" }
}
$compiler = ($dependencies | ForEach-Object { $found[$_] }) -join ';'
$runtime = ($found['kotlin-stdlib-2.4.21.jar'], $found['annotations-23.0.0.jar']) -join ';'
$base = 'app/src/main/java/com/jhaiian/clint/browser'
function Slice($path, $pattern) {
    $source = (Get-Content -Raw -LiteralPath $path) -replace '\r\n', [string][char]10
    $match = [regex]::Match($source, $pattern)
    if (!$match.Success) { throw "Missing production slice in $path ($pattern)" }
    $match.Value
}
$delegate = Slice "$base/delegates/MainLinkDelegate.kt" '(?ms)^private const val GECKO_TOUCH_HOLD_MS.*?(?=^private fun MainActivity.showImageLongPressFor)'
$press = Slice "$base/webview/ClintWebView.kt" '(?ms)^internal class WebPress\(.*?^\}'
$pressContext = Slice "$base/webview/ClintWebView.kt" '(?ms)^internal data class WebPressContext\(.*?^\)'
$pressMethods = Slice "$base/webview/ClintWebView.kt" '(?ms)^    internal fun invalidateWebPress\(.*?(?=^    private fun allowsDragScroll)'
foreach ($method in 'invalidateWebPress','isWebPressCurrent','matchesWebPressPosition','updateWebPress','movedOutsideWebPress','releaseSecondaryMousePress','finishWebPress') {
    $pressMethods = $pressMethods -replace "(?m)^    (?:internal |private )?fun $method\(", "internal fun ClintWebView.$method("
}
$contextMenu = Slice "$base/webview/ClintWebCompat.kt" '(?ms)^class ContextMenuInfo\(.*?^\}'
$controllerPath = "$base/markers/VideoMarkerController.kt"
$controller = Slice $controllerPath '(?ms)^    fun offer\(.*?(?=^    private fun setDesiredState)'
$hit = Slice $controllerPath '(?ms)^    private fun decodeHit\(.*?(?=^    private fun ack)'
$hitClasses = Slice $controllerPath '(?ms)^    private class HitRequest\(.*?(?=^    private val views)'
$constants = (Slice $controllerPath '(?m)^        private const val REQUEST_TIMEOUT = \d+L'), (Slice $controllerPath '(?m)^        internal const val FIXTURE_TARGET = .+'), (Slice $controllerPath '(?m)^        private val token = .+') -join [char]10
$source = Get-Content -Raw -LiteralPath 'tests/markers/offline-menu.kt'
$source = $source.Replace('__CONSTANTS__', $constants).Replace('__HIT_CLASSES__', $hitClasses).Replace('__OFFER__', $controller).Replace('__HIT__', $hit)
$fixture = Join-Path $Scratch 'Offline_menu.kt'
$json = Join-Path $Scratch 'MenuJson.kt'
$jar = Join-Path $Scratch 'offline-menu.jar'
Set-Content -LiteralPath $fixture -Encoding utf8 -Value ($source,$contextMenu,$pressContext,$press,$pressMethods,$delegate)
@'
package org.json

class JSONObject(values: Map<String, Any?> = emptyMap()) {
    private val fields = values.toMutableMap()
    fun opt(key: String) = fields[key]
    fun optJSONObject(key: String) = fields[key] as? JSONObject
    fun optString(key: String) = fields[key] as? String ?: ""
    fun optBoolean(key: String) = fields[key] as? Boolean ?: false
    fun optDouble(key: String) = (fields[key] as? Number)?.toDouble() ?: Double.NaN
    fun put(key: String, value: Any?): JSONObject { fields[key] = value; return this }
    override fun toString() = fields.toString()
}
'@ | Set-Content -LiteralPath $json -Encoding utf8
& java -Xmx384m -cp $compiler org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath $runtime -d $jar "$base/markers/VideoMarkerResolver.kt" $fixture $json
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -Xmx64m -cp "$jar;$runtime" com.jhaiian.clint.browser.markers.Offline_menuKt
exit $LASTEXITCODE

