#!/usr/bin/env bash
# Checks the minified release APK for problems unit tests can't see. Run after assembleRelease.
set -uo pipefail
cd "$(dirname "$0")/.."
APK=$(ls app/build/outputs/apk/release/*.apk | head -1)
ANALYZER=$(ls "$ANDROID_HOME"/cmdline-tools/*/bin/apkanalyzer | head -1)
MAPPING=app/build/outputs/mapping/release/mapping.txt
DEX=$("$ANALYZER" dex packages --defined-only "$APK")
status=0
# Navigation looks these up by reflection while the app starts: each needs its instance and serializer.
for route in HomeRoute SearchRoute LibraryRoute WorksRoute SettingsRoute AddonsRoute ExtensionsRoute PluginsRoute; do
  short=$(sed -n "s/^app\.materialbox\.books\.ui\.$route -> \(.*\):$/\1/p" "$MAPPING")
  if [ -n "$short" ] && grep -qE "[[:space:]]${short//./\\.} .*INSTANCE" <<< "$DEX" && grep -qE "[[:space:]]${short//./\\.} .*serializer\(\)" <<< "$DEX"; then echo "route kept: $route"
  else echo "::error::R8 removed parts of $route; the app would crash at launch"; status=1; fi
done
# Pages that take details have their serializer in a companion instead.
for route in BookRoute WorkRoute ReadRoute GenreRoute ListRoute ChapterRoute SiteRoute; do
  if grep -qE "app\.materialbox\.books\.ui\.$route\\\$Companion .*serializer\(\)" <<< "$DEX"; then echo "route kept: $route"
  else echo "::error::R8 removed parts of $route; the app would crash at launch"; status=1; fi
done
# Android creates these by the name in the manifest.
for cls in BooksApp MainActivity player.ListeningService player.FetchingService update.InstallResult; do
  if grep -qE "^C .*app\.materialbox\.books\.${cls//./\\.}$" <<< "$DEX"; then echo "class kept: $cls"
  else echo "::error::R8 removed or renamed $cls"; status=1; fi
done
if grep -qE "^C .*app\.materialbox\.common\.FamilyProvider$" <<< "$DEX"; then echo "class kept: FamilyProvider"
else echo "::error::R8 removed or renamed FamilyProvider"; status=1; fi
# The addons' engine is native code that calls back into these by name.
if grep -qE "^C .*com\.dokar\.quickjs\.QuickJs$" <<< "$DEX"; then echo "class kept: QuickJs"
else echo "::error::R8 removed or renamed the addon engine"; status=1; fi
# Mihon extensions are compiled against these, by name.
for cls in eu.kanade.tachiyomi.source.online.HttpSource eu.kanade.tachiyomi.source.model.SChapter eu.kanade.tachiyomi.network.NetworkHelper eu.kanade.tachiyomi.network.JavaScriptEngine app.cash.quickjs.QuickJs app.cash.quickjs.QuickJsException uy.kohesive.injekt.InjektKt rx.Observable okhttp3.OkHttpClient org.jsoup.nodes.Document kotlinx.serialization.json.Json kotlin.text.StringsKt androidx.preference.ListPreference nl.adaptivity.xmlutil.serialization.XML kotlinx.datetime.LocalDate okhttp3.zstd.Zstd; do
  if grep -qE "^C .*[[:space:]]${cls//./\\.}$" <<< "$DEX"; then echo "extensions can use: $cls"
  else echo "::error::R8 removed or renamed $cls; Mihon extensions would fail"; status=1; fi
done
# The steps that extensions look for by name before they load anything.
for cls in UncaughtExceptionInterceptor UserAgentInterceptor CloudflareInterceptor; do
  if grep -qE "^C .*eu\.kanade\.tachiyomi\.network\.interceptor\.$cls$" <<< "$DEX"; then echo "extensions can find: $cls"
  else echo "::error::R8 removed or renamed $cls; many Mihon extensions would refuse to run"; status=1; fi
done
# Private, but some extensions replace it by name.
if grep -qE "HttpSource .*headers\\\$delegate" <<< "$DEX"; then echo "extensions can use: the headers of HttpSource"
else echo "::error::R8 removed or renamed a private field that extensions use"; status=1; fi
FILES=$(unzip -l "$APK")
if grep -q "assets/novels.js" <<< "$FILES"; then echo "libraries included: light novel plugins"
else echo "::error::The libraries of light novel plugins are missing"; status=1; fi
for abi in arm64-v8a armeabi-v7a x86_64; do
  if grep -q "lib/$abi/libquickjs.so" <<< "$FILES"; then echo "engine included: $abi"
  else echo "::error::The addon engine is missing for $abi"; status=1; fi
done
exit $status
