#!/usr/bin/env python3
"""
LiquidGboard patcher: applies the LiquidGboard smali/manifest/resource patches to an
apktool-decoded PixelBoard (Gboard 18.4.1.985164140) tree.

Input: stock Gboard 18.4.1.985164140 (split APKs merged into one, e.g. with APKEditor), or
PixelBoard's repack of the same build.

Usage: liquidgboard_patch.py <decoded_dir> [--package com.liquidgboard.keyboard] [--personal]

  --package   package id of the built keyboard (installs next to PixelBoard/Gboard)
  --personal  (PixelBoard input only) removes PixelBoard's GitHub support row and author footer.
              Off by default: builds from PixelBoard keep its credit.

Gboard's code is obfuscated per build, so these patches target exactly Gboard 18.4.1.985164140.
"""
import argparse, pathlib, re, sys, time

ap = argparse.ArgumentParser()
ap.add_argument('decoded')
ap.add_argument('--package', default='com.liquidgboard.keyboard')
ap.add_argument('--personal', action='store_true')
ap.add_argument('--extra-libs', help='dir with lib/<abi>/*.so to add (e.g. libdictation_jni.so from the dictation split)')
args = ap.parse_args()
D = pathlib.Path(args.decoded)
NEW = args.package
H = 'Lcom/liquidglass/kb/Haptics;'
G = 'Lcom/liquidglass/kb/Glass;'

def die(msg):
    sys.exit('patch failed: ' + msg + '\n(is this PixelBoard Gboard 18.4.1.985164140?)')

def one(glob):
    hits = list(D.glob(glob))
    if len(hits) != 1: die(f'{glob}: expected 1 file, found {len(hits)}')
    return hits[0]

def add_attach(glob, superclass, call):
    f = one(glob); t = f.read_text()
    if 'onAttachedToWindow' in t: die(f'{f.name} already has onAttachedToWindow')
    t += f'''
.method protected onAttachedToWindow()V
    .locals 0

    invoke-super {{p0}}, {superclass}->onAttachedToWindow()V

    invoke-static {{p0}}, {G}->{call}(Landroid/view/View;)V

    return-void
.end method
'''
    f.write_text(t); print('  hook', f.name, '->', call)

m = D / 'AndroidManifest.xml'
_pm = re.search(r'package="([^"]+)"', m.read_text())
OLD = _pm.group(1) if _pm else ''
PIXELBOARD = OLD == 'com.akshaykadam.pixelboard'
if OLD not in ('com.google.android.inputmethod.latin', 'com.akshaykadam.pixelboard'): die('not Gboard / PixelBoard: ' + OLD)
print('input:', 'PixelBoard repack' if PIXELBOARD else 'stock Gboard', OLD)

print('[1] haptics: PressEffectPlayerImpl -> Honor haptic engine')
pny = one('smali*/pny.smali'); s = pny.read_text()
s, n = re.subn(r'invoke-virtual \{(\w+), (\w+)\}, Landroid/view/View;->performHapticFeedback\(I\)Z',
               rf'invoke-static {{\1, \2}}, {H}->perform(Landroid/view/View;I)Z', s)
s = s.replace('.method public final d(Landroid/view/View;I)V\n    .locals 2\n',
              f'.method public final d(Landroid/view/View;I)V\n    .locals 2\n\n    invoke-static {{p1}}, {H}->note(Landroid/view/View;)V\n', 1)
s = s.replace('.method public final f(I)V\n    .locals 2\n',
              f'.method public final f(I)V\n    .locals 2\n\n    invoke-static {{p1}}, {H}->vibrate(I)Z\n\n    move-result v0\n\n    if-eqz v0, :lkb_0\n\n    return-void\n\n    :lkb_0\n', 1)
if s.count(H) != n + 2 or n == 0: die('haptic hooks')
pny.write_text(s)

print('[2] glass + touch hooks on InputView')
iv = one('smali*/com/google/android/libraries/inputmethod/inputview/InputView.smali'); t = iv.read_text()
mo = re.search(r'(\.method public final dispatchTouchEvent\(Landroid/view/MotionEvent;\)Z\n    \.locals \d+\n)', t)
if not mo: die('InputView.dispatchTouchEvent')
t = t.replace(mo.group(1), mo.group(1) + f'\n    invoke-static {{p0, p1}}, {H}->touch(Landroid/view/View;Landroid/view/MotionEvent;)V\n', 1)
t += f'''
.method protected onAttachedToWindow()V
    .locals 0

    invoke-super {{p0}}, Landroid/widget/FrameLayout;->onAttachedToWindow()V

    invoke-static {{p0}}, {G}->attach(Landroid/view/View;)V

    return-void
.end method
'''
iv.write_text(t)

print('[3] popups, keys, drag tile')
add_attach('smali*/qlf.smali', 'Landroid/widget/LinearLayout;', 'popup')
add_attach('smali*/com/google/android/libraries/inputmethod/popup/MaterialRectangularPopupView.smali', 'Landroid/widget/FrameLayout;', 'popup')
add_attach('smali*/com/google/android/libraries/inputmethod/popup/SilkRectangularPopupView.smali', 'Landroid/widget/FrameLayout;', 'popup')
add_attach('smali*/com/google/android/libraries/inputmethod/accesspoint/impl/AccessPointDragPopupView.smali', 'Landroid/widget/FrameLayout;', 'popup')
add_attach('smali*/com/google/android/libraries/inputmethod/widgets/SoftKeyView.smali', 'Landroid/widget/FrameLayout;', 'key')

print('[4] SoftKeyView background gate (Gboard re-skins keys on refresh)')
f = one('smali*/com/google/android/libraries/inputmethod/widgets/SoftKeyView.smali'); t = f.read_text()
t += f'''
.method public setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V
    .locals 1

    invoke-static {{p0, p1}}, {G}->keyBackground(Landroid/view/View;Landroid/graphics/drawable/Drawable;)Z

    move-result v0

    if-eqz v0, :lkb_set

    return-void

    :lkb_set
    invoke-super {{p0, p1}}, Landroid/widget/FrameLayout;->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V

    return-void
.end method
'''
f.write_text(t)

print('[5] held-delete slider ticks (onUpdateSelection)')
pb = one('smali*/pbb.smali'); t = pb.read_text()
old = '.method public final onUpdateSelection(IIIIII)V\n    .locals 1\n'
if old not in t: die('onUpdateSelection')
pb.write_text(t.replace(old, old + f'\n    invoke-static {{p1, p3}}, {H}->selection(II)V\n', 1))

if not PIXELBOARD:
    print('[5b] own feature flags: Rambler voice + AI Writing Tools (odx.g), download guard (sqk.c)')
    od = one('smali*/odx.smali'); t = od.read_text()
    old_g = ('.method public final g()Ljava/lang/Object;\n    .locals 2\n\n    .line 1\n    iget-object v0, p0, Lodx;->f:Loeg;')
    mo = re.search(r'(\.method public final g\(\)Ljava/lang/Object;\n    \.locals 2\n.*?iget-object v0, p0, Lodx;->f:Loeg;.*?if-eqz v0, :cond_0.*?)iget-object p0, v0, Loeg;->a:Ljava/lang/Object;(.*?)return-object p0', t, re.S)
    if not mo: die('flag getter odx.g')
    t = t[:mo.start()] + mo.group(1) + ('iget-object v1, v0, Loeg;->a:Ljava/lang/Object;\n\n    iget-object v0, p0, Lodx;->a:Ljava/lang/String;\n\n'
        '    invoke-static {v0, v1}, Lcom/liquidglass/kb/Flags;->value(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;\n\n'
        '    move-result-object p0\n') + mo.group(2) + 'return-object p0' + t[mo.end():]
    od.write_text(t)
    sq = one('smali*/sqk.smali'); t = sq.read_text()
    hdr2 = '.method public final c(Ljava/lang/String;Lsrc;Ljava/util/function/Consumer;)V\n    .locals 8\n'
    if hdr2 not in t: die('download guard sqk.c')
    sq.write_text(t.replace(hdr2, hdr2 + '\n    invoke-static {p1, p2}, Lcom/liquidglass/kb/Flags;->skipDownload(Ljava/lang/String;Ljava/lang/Object;)Z\n\n'
                            '    move-result v0\n\n    if-eqz v0, :lkb_dl\n\n    return-void\n\n    :lkb_dl\n', 1))

print('[5c] signature check: Gboard refuses to run when not signed by Google (ryi.a)')
ry = one('smali*/ryi.smali'); t = ry.read_text()
hdr3 = '.method public static a(Landroid/content/Context;Ljava/lang/String;)Z\n    .locals 6\n'
if hdr3 not in t: die('signature verifier ryi.a')
if hdr3 + '\n    const/4 v0, 0x1\n\n    return v0' not in t:
    ry.write_text(t.replace(hdr3, hdr3 + '\n    const/4 v0, 0x1\n\n    return v0\n', 1))

print('[6] package id', NEW)
x = m.read_text()
x = x.replace(f'package="{OLD}"', f'package="{NEW}"')
x = re.sub(r'android:authorities="' + re.escape(OLD), f'android:authorities="{NEW}', x)
for perm in ('pixelbundle.RECEIVER', 'DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'):
    x = x.replace(f'{OLD}.{perm}', f'{NEW}.{perm}')
for f in ('res/xml/settings.xml', 'res/xml/settings_legacy.xml'):
    p = D / f; p.write_text(p.read_text().replace(f'android:targetPackage="{OLD}"', f'android:targetPackage="{NEW}"'))
for f in (D.glob('smali*/com/akshaykadam/**/*.smali') if PIXELBOARD else []):
    t = f.read_text()
    t2 = re.sub(r'(const-string [pv]\d+, ")' + re.escape(OLD) + r'"', rf'\g<1>{NEW}"', t)
    if t2 != t: f.write_text(t2)

print('[7] LiquidGboard settings activity + entry, app name')
act = ('<activity android:name="com.liquidglass.kb.SettingsActivity" android:exported="true" '
       'android:label="LiquidGboard" android:theme="@android:style/Theme.DeviceDefault.DayNight" android:taskAffinity=""/>')
x = x.replace('</application>', act + '\n    </application>', 1)
x = re.sub(r'android:allowBackup="true"', 'android:allowBackup="false"', x, count=1)
x = re.sub(r'(<application\b[^>]*?android:label=")[^"]*(")', r'\1LiquidGboard\2', x, count=1)

print('[8] debloat: debug / telemetry / account / cross-profile / on-device training components off')
OFF = ['WebDebugBridgeContentProvider', 'AppDoctorReceiver', 'DecoderStateReportActivity', 'QualityBugReportActivity',
       'FeatureSplitDebugActivity', 'ColdStartupTraceContentProvider', 'LifeboatReceiver', 'FeatureSplitMultiprocessMetricsService',
       'AccountRemovedBroadcastReceiver', 'AccountsCapabilitiesChangedReceiver', 'LinkReceivingLauncherActivity',
       'SharingLinkReceiveActivity', 'CrossProfileConnector_Service', 'CanInteractAcrossProfilesBroadcastReceiver',
       'ExampleStoreServiceMultiplexer', 'SpeechPrecomputedFeatureExampleStoreService', 'NwpSanityCheckEvalExampleStoreService',
       'LocalComputationResultHandlingService', 'FederatedResultHandlingService']
def off(mo):
    tag = mo.group(0)
    if 'android:enabled=' in tag: return re.sub(r'android:enabled="[^"]*"', 'android:enabled="false"', tag)
    return tag.replace(mo.group(1), mo.group(1) + ' android:enabled="false"', 1)
for name in OFF:
    x = re.sub(r'(<(?:activity|service|receiver|provider))\b[^>]*android:name="[^"]*\.' + re.escape(name) + r'"[^>]*>', off, x)
for perm in ('android.permission.INJECT_KEY_EVENTS', 'android.permission.GET_PACKAGE_SIZE'):
    x = re.sub(r'\s*<uses-permission[^>]*android:name="' + re.escape(perm) + r'"[^>]*/>', '', x)
x = re.sub(r'\s*<uses-permission[^>]*READ_DEVICE_ORIGIN_FIRST_PARTY[^>]*/>', '', x)
if 'android.permission.QUERY_ALL_PACKAGES' not in x:
    x = x.replace('<application', '<uses-permission android:name="android.permission.QUERY_ALL_PACKAGES"/>\n    <application', 1)
# new versionCode so Gboard rebuilds its cached keyboard layouts
vc = 176027078 + int(time.time()) // 60   # minutes since 1970: always increases (no wrap -> no downgrade refusals)
x = re.sub(r'android:versionCode="\d+"', f'android:versionCode="{vc}"', x, count=1) if 'android:versionCode=' in x \
    else x.replace('<manifest ', f'<manifest android:versionCode="{vc}" ', 1)
m.write_text(x)

print('[9] settings: LiquidGboard entry on top, Theme entry removed (glass replaces themes)')
sx = D / 'res/xml/settings.xml'; t = sx.read_text()
# reuse the Theme entry's icon for ours (resource names differ: obfuscated in stock Gboard)
_ti = re.search(r'<[^>]*ThemeListingFragment[^>]*>', t)
_icon = re.search(r'android:icon="([^"]+)"', _ti.group(0)).group(1) if _ti and 'android:icon=' in _ti.group(0) else '@android:drawable/ic_menu_preferences'
entry = ('''    <androidx.preference.PreferenceCategory>
        <com.google.android.libraries.inputmethod.settings.widget.HeaderPreference android:icon="''' + _icon + '''" android:persistent="false" android:title="LiquidGboard" android:summary="Liquid glass, haptics and smart features" android:selectable="true" android:key="liquid_glass_entry">
            <intent android:targetPackage="''' + NEW + '''" android:action="android.intent.action.MAIN" android:targetClass="com.liquidglass.kb.SettingsActivity" />
        </com.google.android.libraries.inputmethod.settings.widget.HeaderPreference>
        <com.google.android.libraries.inputmethod.settings.widget.HeaderPreference android:icon="''' + _icon + '''" android:persistent="false" android:title="Rambler &amp; AI" android:summary="Next-gen voice typing and AI Writing Tools" android:selectable="true" android:key="liquid_ai_entry">
            <intent android:targetPackage="''' + NEW + '''" android:action="android.intent.action.MAIN" android:targetClass="com.liquidglass.kb.SettingsActivity">
                <extra android:name="section" android:value="ai" />
            </intent>
        </com.google.android.libraries.inputmethod.settings.widget.HeaderPreference>
    </androidx.preference.PreferenceCategory>
''')
t = t.replace('  xmlns:android="http://schemas.android.com/apk/res/android">\n', '  xmlns:android="http://schemas.android.com/apk/res/android">\n' + entry, 1)
if 'liquid_glass_entry' not in t: die('settings.xml: could not insert the LiquidGboard entry')
sx.write_text(t)
# the legacy settings screen gets the same way in
lx = D / 'res/xml/settings_legacy.xml'
if lx.exists():
    lt = lx.read_text()
    if 'liquid_glass_entry' not in lt:
        lt = lt.replace('  xmlns:android="http://schemas.android.com/apk/res/android">\n', '  xmlns:android="http://schemas.android.com/apk/res/android">\n' + entry, 1)
        lx.write_text(lt)
for f in ('res/xml/settings.xml', 'res/xml/settings_legacy.xml'):
    p = D / f
    p.write_text(re.sub(r'\n\s*<com\.google\.android\.libraries\.inputmethod\.settings\.widget\.HeaderPreference[^>]*ThemeListingFragment[^>]*/>', '', p.read_text()))

if PIXELBOARD:
  print('[10] AI Writing Tools: open PixelBoard\'s Pixel-only device gate')
  f = D / 'smali/com/akshaykadam/pixelboard/extension/writingtools/GboardAiWritingToolsDeviceSupport.smali'; t = f.read_text()
  hdr = '.method public static isSupportedDevice()Z\n    .locals 3\n'
  if hdr not in t: die('writing tools gate')
  f.write_text(t.replace(hdr, hdr + '\n    const/4 v0, 0x1\n\n    return v0\n', 1))

  print('[11] patches screen titles')
  cat = D / 'smali/com/akshaykadam/pixelboard/extension/settings/GboardSettingsTextCatalog.smali'
  cat.write_text(cat.read_text().replace('"Gboard Patches"', '"LiquidGboard"'))
  pa = D / 'smali/com/akshaykadam/pixelboard/extension/settings/GboardPatchesSettingsActivity.smali'
  pa.write_text(pa.read_text().replace('const-string p1, "Patches"', 'const-string p1, "LiquidGboard"'))

if args.personal and PIXELBOARD:
    print('[personal] removing PixelBoard GitHub support row and author footer')
    av = D / 'smali/com/akshaykadam/pixelboard/extension/advancedvoice/GboardAdvancedVoiceSettingsFeature.smali'
    t = av.read_text()
    star = re.search(r'\n    new-instance v2, Lcom/akshaykadam/pixelboard/extension/settings/GboardPatchesSettingsContract\$Section;\n\n    const/4 v4, 0x0\n\n    invoke-direct \{v2, v4, v0\}, Lcom/akshaykadam/pixelboard/extension/settings/GboardPatchesSettingsContract\$Section;-><init>\(Ljava/lang/String;Ljava/util/List;\)V\n\n    const/4 v0, 0x4\n\n    aput-object v2, v7, v0\n', t)
    if star:
        t = t[:star.start()] + '\n' + t[star.end():]
        t = re.sub(r'const/4 v7, 0x5\n\n    new-array v7, v7, \[Lcom/akshaykadam/pixelboard/extension/settings/GboardPatchesSettingsContract\$Section;',
                   'const/4 v7, 0x4\n\n    new-array v7, v7, [Lcom/akshaykadam/pixelboard/extension/settings/GboardPatchesSettingsContract$Section;', t, count=1)
        av.write_text(t)
    pa.write_text(pa.read_text().replace('const-string v5, "Akshay Kadam"', 'const-string v5, "LiquidGboard"', 1))

print('[5d] Rambler widget (own window): glass its keys + AI glow')
_rw = list(D.glob('smali*/com/google/android/libraries/inputmethod/companionwidget/widget/RamblerAlWidgetSoftKeyboardView.smali'))
if _rw:
    t = _rw[0].read_text()
    HOOK = '    invoke-static {p0}, Lcom/liquidglass/kb/Glass;->ramblerWidget(Landroid/view/View;)V\n'
    if 'Glass;->ramblerWidget' not in t:
        for sup in ('invoke-super {p0}, Lcom/google/android/libraries/inputmethod/companionwidget/widget/WidgetSoftKeyboardView;->onDetachedFromWindow()V\n',
                    'invoke-super {p0, p1, p2}, Lcom/google/android/libraries/inputmethod/companionwidget/widget/WidgetSoftKeyboardView;->onVisibilityChanged(Landroid/view/View;I)V\n'):
            if sup not in t: die('rambler widget ' + sup[:60])
            t = t.replace(sup, sup + '\n' + HOOK, 1)
        _rw[0].write_text(t)
else:
    print('  (no Rambler widget in this Gboard build)')

import shutil as _sh
if args.extra_libs:
    for so in pathlib.Path(args.extra_libs).glob('lib/*/*.so'):
        dst = D / 'lib' / so.parent.name / so.name
        dst.parent.mkdir(parents=True, exist_ok=True)
        _sh.copy(so, dst); print('  extra lib', so.parent.name + '/' + so.name)
if not (D / 'lib/arm64-v8a/libdictation_jni.so').exists():
    print('  WARNING: libdictation_jni.so missing: Rambler voice typing needs the dictation split '
          '(use the full .apkm bundle from APKMirror, or --extra-libs)')

print('[12] multidex balance: our hooks add method references; stock dexes sit at the 64K limit')
import shutil
dirs = sorted([d for d in D.iterdir() if d.is_dir() and re.fullmatch(r'smali(_classes\d+)?', d.name)],
              key=lambda d: int(d.name[13:] or 1) if d.name != 'smali' else 1)
nxt = max(int(d.name[13:]) if d.name != 'smali' else 1 for d in dirs) + 1
for d in dirs:
    hooked = any('Lcom/liquidglass/kb/' in f.read_text(errors='ignore') for f in d.glob('*.smali'))
    if not hooked or d.name == 'smali':
        continue  # keep the main dex as-is
    # move ~15% of this dex's untouched top-level classes into a fresh dex
    cand = [f for f in sorted(d.glob('*.smali')) if 'Lcom/liquidglass/kb/' not in f.read_text(errors='ignore')]
    take = cand[: max(400, len(cand) * 15 // 100)]
    dst = D / f'smali_classes{nxt}'; dst.mkdir(exist_ok=True); nxt += 1
    for f in take:
        shutil.move(str(f), str(dst / f.name))
    print(f'  {d.name}: moved {len(take)} classes -> {dst.name}')
main = D / 'smali'
if any('Lcom/liquidglass/kb/' in f.read_text(errors='ignore') for f in main.glob('*.smali')):
    cand = [f for f in sorted(main.glob('*.smali')) if 'Lcom/liquidglass/kb/' not in f.read_text(errors='ignore')]
    take = cand[: len(cand) * 10 // 100]
    dst = D / f'smali_classes{nxt}'; dst.mkdir(exist_ok=True)
    for f in take:
        shutil.move(str(f), str(dst / f.name))
    print(f'  smali: moved {len(take)} classes -> {dst.name}')

print('done')
