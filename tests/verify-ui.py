#!/usr/bin/env python3
"""Static source, Xposed metadata and bilingual resource contracts; NOT rendering, accessibility or device certification."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'app/src/main/java/io/github/skydomainedge/focusweave'
RES = ROOT / 'app/src/main/res'
XPOSED_META = ROOT / 'app/src/main/resources/META-INF/xposed'
checks = 0

def check(value, message):
    global checks
    if not value:
        raise AssertionError(message)
    checks += 1

def read_utf8(path):
    return path.read_text(encoding='utf-8')

def text(name):
    return read_utf8(SRC / name)

main = text('ui/MainActivity.kt')
components = text('ui/components/WeaveComponents.kt')
apps = text('ui/screens/AppScreens.kt')
overview = text('ui/screens/OverviewScreens.kt')
selection = text('ui/SourceSelection.java')
repo = text('data/FocusRepository.kt')
data_paths = sorted((SRC / 'data').rglob('*.kt'))
all_data = '\n'.join(read_utf8(p) for p in data_paths)
focus_module = text('hook/FocusModule.java')
focus_access = text('hook/FocusAccess.java')
ui_paths = sorted((SRC / 'ui').rglob('*.kt'))
all_ui = '\n'.join(read_utf8(p) for p in ui_paths)
all_prod_paths = sorted(list(SRC.rglob('*.java')) + list(SRC.rglob('*.kt')))
all_prod = '\n'.join(read_utf8(p) for p in all_prod_paths)

# Core Modern Xposed API 102 and safety-line invariants (replaces legacy byte-for-byte preview.4 hash freeze).
check(read_utf8(XPOSED_META / 'java_init.list').strip() == 'io.github.skydomainedge.focusweave.hook.FocusModule',
      'xposed java_init.list entry class invariant')
check(read_utf8(XPOSED_META / 'scope.list').strip() == 'system',
      'xposed scope.list pinned to system')
module_props = {}
for line in read_utf8(XPOSED_META / 'module.prop').splitlines():
    if line.strip() and not line.strip().startswith('#'):
        k, v = line.split('=', 1)
        check(k.strip() not in module_props, 'duplicate module.prop key: ' + k.strip())
        module_props[k.strip()] = v.strip()
check(module_props == {
    'minApiVersion': '102',
    'targetApiVersion': '102',
    'staticScope': 'true',
    'autoHotReload': 'false',
}, 'xposed module.prop API 102 staticScope contract')
check(not (ROOT / 'app/src/main/assets/xposed_init').exists(), 'no legacy assets/xposed_init')
check('class FocusModule extends XposedModule' in focus_module and 'public FocusModule() {}' in focus_module,
      'FocusModule modern entry class and public no-arg constructor')
check(focus_module.count('ExceptionMode.PASSTHROUGH') >= 2,
      'both system_server hooks require ExceptionMode.PASSTHROUGH')
check('param.isSystemServer()' in focus_module and 'if (!systemServer' in focus_module,
      'FocusModule restricts hooks to system_server')
check(re.findall(r'\bhook\(([^)]+)\)', focus_module) == ['access.fromGain', 'access.frameworkLoss'],
      'only handleFocusLossFromGain and frameworkHandleFocusLoss are hooked')
check('"requestAudioFocus"' not in focus_access and '"handleFocusGain"' not in focus_access,
      'no requestAudioFocus or handleFocusGain reflection target')
check('de.robv.android.xposed' not in all_prod, 'no legacy Xposed API import in production sources')

for forbidden in ('TemporaryProbe', 'ProbeGuard', 'probe_enabled', 'FocusWeaveProbe',
                  'KEEP_COMMITTED', 'APP_CALLBACK_COMMITTED',
                  'FocusWeaveP0', 'FW_P0_V1', 'FocusWeave-p0log'):
    check(forbidden not in all_prod, 'no temporary probe or debug telemetry implementation in src/main: ' + forbidden)
for forbidden in ('runningTargets', 'ProcessBuilder', 'Runtime.getRuntime', 'ACTION_SEND'):
    check(forbidden not in all_ui + all_data, 'no diagnostic/permission expansion: ' + forbidden)

# Verify Release compile-time no-op telemetry stubs remain strictly inert and free of Debug code.
rel_hook_telemetry = read_utf8(ROOT / 'app/src/release/java/io/github/skydomainedge/focusweave/hook/FocusTelemetry.java')
rel_ui_telemetry = read_utf8(ROOT / 'app/src/release/java/io/github/skydomainedge/focusweave/ui/debug/DebugTelemetryBridge.kt')
check('static final boolean ENABLED = false;' in rel_hook_telemetry, 'release FocusTelemetry compile-time disabled')
for forbidden in ('FocusWeaveP0', 'FW_P0_V1', 'FocusWeave-p0log', 'ArrayBlockingQueue', 'Log.d'):
    check(forbidden not in rel_hook_telemetry, 'release FocusTelemetry stub has no telemetry logic: ' + forbidden)
check('const val DEBUG_TELEMETRY_UI_ENABLED = false' in rel_ui_telemetry, 'release DebugTelemetryBridge compile-time disabled')
for forbidden in ('FocusWeaveP0', 'FW_P0_V1', 'ClipboardManager', 'collect_p0_log'):
    check(forbidden not in rel_ui_telemetry, 'release DebugTelemetryBridge stub has no telemetry UI: ' + forbidden)
dbg_ui_telemetry = read_utf8(ROOT / 'app/src/debug/java/io/github/skydomainedge/focusweave/ui/debug/DebugTelemetryBridge.kt')
for forbidden in ('runningTargets', 'ProcessBuilder', 'Runtime.getRuntime', 'ACTION_SEND'):
    check(forbidden not in dbg_ui_telemetry, 'debug telemetry UI has no shell/share/permission expansion: ' + forbidden)

check('MaterialExpressiveTheme(colorScheme = colors)' in main, 'existing theme seam retained')
check('@file:OptIn' not in all_ui, 'no global experimental opt-in')
check('ExperimentalMaterial3ExpressiveApi' not in all_ui, 'no unsupported decorative APIs')
check('mutableIntStateOf(0)' in main and 'mutableStateOf<String?>(null)' in main,
      'root page and selected ownership retained')
check('var sources by rememberSaveable' in main, 'same source child route')
for name in ('overviewScroll', 'appScroll', 'guideScroll', 'detailScroll', 'sourceScroll'):
    check(name in main, 'hoisted list scroll state: ' + name)
for name in ('appQuery', 'appSystem'):
    check('var ' + name + ' by rememberSaveable' in main, 'saveable search/filter state: ' + name)
check('if (imeVisible) dismissInput()' in main and 'else if (sources) sources = false' in main,
      'IME then source then detail return order')
check('NavigationBarItem(' in main and 'NavigationRailItem(' in main, 'window-aware navigation variants')
check('maxWidth >= WeaveLayout.railThreshold' in main and 'route.depth == 0' in main,
      'rail is a product width adaptation, no second state owner')
check(main.count('.imePadding()') == 1 and main.count('.consumeWindowInsets(padding)') == 1,
      'single IME and scaffold content inset owner')
check('repository.refresh()' in main and 'app == null' in main and 'fw_app_missing' in main,
      'unavailable package fallback and refresh reachable')
check('fw_back_to_apps' in main, 'explicit non-gesture route fallback')

for marker in ('Role.Switch', 'Role.RadioButton', 'clearAndSetSemantics', 'rowMinimum', 'heading()'):
    check(marker in components, 'common semantics/touch contract: ' + marker)
check('val rowMinimum = 64.dp' in components, 'product touch reserve above 48dp')
check('onCheckedChange = null' in components and '.toggleable(' in components,
      'row is one mutation owner; inner switch has no callback')
check('ImeAction.Search' in components and 'keyboard?.hide(); focus.clearFocus()' in components,
      'search IME action dismisses without submitting duplicate rule writes')
check('state.scanError' in components and 'state.localError' in components and 'onRetry = onRefresh' in components,
      'scan/save failures visible with retry')
check('state.notices.joinToString' in components, 'identity-change notices preserved')
for screen in ('AppsScreen', 'RuleDetailScreen', 'SourcesScreen'):
    check('fun ' + screen + '(' in apps and screen + '(' in main, 'screen wired: ' + screen)
for screen in ('OverviewScreen', 'GuideScreen'):
    check('fun ' + screen + '(' in overview and screen + '(' in main, 'screen wired: ' + screen)
for option in ('ignoreGain', 'ignoreTransient', 'Duck.SYSTEM', 'Duck.IGNORE', 'Duck.APP_CALLBACK', 'polite', 'sources'):
    check(option in apps, 'rule action mapping retained: ' + option)
check('enabled = app.ordinaryUid' in apps and 'enabled = blockReason == null' in apps,
      'identity enable gates preserved without gating editing on master')
check('state.localError == null' not in overview,
      'retryable local errors cannot permanently disable master/experiment switch')
check('repository.updateGlobal(enabled = it)' in overview and 'repository.updateGlobal(experimental = it)' in overview,
      'master and API37 experiment retained')
for state in ('state.framework', 'state.api', 'state.scope', 'state.snapshot.revision', 'state.syncedRevision',
              'state.apps.size', 'targetSdkVersion'):
    check(state in overview, 'technical parameter reachable: ' + state)
check('state.sync' in overview,
      'repository-owned submission text rendered without parsing localized prose')
check('selectableGroup()' in apps, 'duck options are a radio group')
check('BidiFormatter.getInstance().unicodeWrap' in apps, 'bidi-safe identity display')
check('source.packageName' in apps and 'source.uid' in apps, 'sources retain package and UID, not label aliases')
check('SourceSelection.update(' in apps, 'source event uses tested SourceSelection helper')
check('if (confirmClear) AlertDialog' in apps and 'emptyList()' in apps,
      'broaden-to-all requires explicit confirmation')
check('onDismissRequest' in apps and 'confirmClear = false' in apps,
      'dialog cancel resets confirmation without rule write')
check('unavailable' in apps and 'saved_$pkg' in apps, 'unavailable saved sources remain visible/removable')
check('com.bilibili.app.in' not in all_ui + all_data and 'tv.danmaku.bili' not in all_ui + all_data,
      'no hardcoded alias or automatic source migration')

check('getSharedPreferences("focusweave_local"' in repo and 'getRemotePreferences("focusweave")' in repo,
      'preferences identities unchanged')
check(re.findall(r'put(?:String|Boolean|Long|Int)\("([^"\n]+)"', repo) == ['snapshot', 'snapshot'],
      'writes only schema1 snapshot')
check('revision = Math.addExact(mutable.value.snapshot.revision, 1L)' in repo and repo.count('revision =') == 1,
      'no revision migration, only normal save increments')
check('RepositoryRules.planRuleUpdate(' in repo and 'source.sharedUid' in all_data and 'source.uid == current.uid' in all_data,
      'ordinary, distinct and non-shared UID source addition validation wired')
check('R.string.sp_shared_uid' in apps and 'Build.VERSION.SDK_INT > 37' in overview and 'R.string.ov_route_unsupported' in overview,
      'shared UID source block hint and SDK > 37 unsupported route messaging wired')
check('RepositoryRules.reconcileRules(' in repo and 'installed.blockedReason != null' in all_data and 'installed.uid != r.uid' in all_data,
      'scan invalidation and rule cleanup safety wired')
check('RepositoryRules.classifyScope(' in repo and '"system" in selected' in all_data and '"android" in selected' in all_data,
      'scope checks stable identifiers, not localized messages')
check('AppIconCache.evictPackage(' in repo, 'package broadcast evicts app icon cache on update/removal')
check('createBoundedLruMap' in main and 'MAX_APP_MEMORIES' in main, 'per-app UI memory saver uses bounded LRU cap')
check('commitLocalLocked(text)' in repo and 'not independent IPC readback' in repo,
      'same authoritative commit and receipt boundary')
check('mutable.value.localError != null' in repo, 'original synchronization guard retained')

# Feature Delta: motion topology, accessibility isolation, grouped shapes and adaptive icons.
motion = text('ui/components/WeaveMotion.kt')
shapes = text('ui/components/GroupedRowShape.kt')
check('AnimatedContent(targetState = route' in main and 'targetRoute.selected' in main,
      'animated outgoing content uses immutable route identity')
check('targetRoute.sources' in main and 'targetRoute.page' in main and 'SaveableStateProvider(targetRoute.key)' in main,
      'route-keyed rendering and saved state')
check('isCurrent(targetRoute)' in main and 'LocalWeaveInteractionAllowed provides allowed' in main,
      'stale route event-time ownership guard')
check('onPreviewKeyEvent' in main and 'cancelFocusChange()' in main and 'PointerEventPass.Initial' in main,
      'outgoing keyboard, focus and pointer isolation')
check('defaultSpatialSpec' in main and 'defaultEffectsSpec' in main and 'fastEffectsSpec' in main,
      'spatial/effects use public theme motion scheme')
check('RouteMotion.FORWARD' in main and 'RouteMotion.BACK' in main and 'LocalLayoutDirection.current' in main,
      'forward/back is hierarchical and RTL-aware')
check('if (reduce)' in main and 'EnterTransition.None' in main, 'zero-motion route fallback')
check('ContentObserver' in motion and 'ANIMATOR_DURATION_SCALE' in motion and 'unregisterContentObserver' in motion,
      'live system animation setting observation with teardown')
check('catch (_: RuntimeException)' in motion and 'else true' in motion,
      'settings failure conservatively disables decoration, never crashes UI')
check('Column(modifier =' in motion and 'Arrangement.spacedBy(16.dp)' in motion,
      'disclosure children remain vertically laid out while animating')
check('WeaveDisclosure(visible = technicalExpanded)' in overview and
      'WeaveDisclosure(visible = detailsExpanded)' in overview and 'WeaveDisclosure(visible = details)' in apps,
      'technical/help/detail disclosures animate both ways')
check('val interactionAllowed = LocalWeaveInteractionAllowed.current' in apps and
      'if (interactionAllowed()) repository.updateGlobal(enabled = it)' in overview,
      'mutation entry guards cover exiting screens')
check('itemsIndexed' in apps and 'groupedRowShape(index, apps.size)' in apps and
      'groupedRowShape(index, visible.size)' in apps and 'groupedRowShape(index, unavailable.size)' in apps,
      'group endpoints follow filtered actual membership')
for token in ('index == 0', 'index == count - 1', 'outer.topStart', 'inner.bottomEnd'):
    check(token in shapes, 'theme-based single/first/middle/last shape: ' + token)
check('.clip(shape)' in apps and 'shape = shape' in apps, 'ripple and row share clipped silhouette')
check('shape = CircleShape' in components and 'collectIsFocusedAsState' in components and 'BorderStroke' in components,
      'search capsule retains an explicit focus boundary')
check('fastEffectsSpec' in components and 'snap<' in components,
      'search colors use effects motion with no-animation fallback')
check('Modifier.size(size).clip(MaterialTheme.shapes.medium)' in components,
      'application avatars clipped to theme shape')
manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot()
ns = '{http://schemas.android.com/apk/res/android}'
application = manifest.find('application')
check(application.attrib[ns + 'icon'] == '@mipmap/ic_launcher' and
      application.attrib[ns + 'roundIcon'] == '@mipmap/ic_launcher_round', 'adaptive launcher and round icon referenced')
check(application.attrib.get(ns + 'allowBackup') == 'false', 'backup disabled in manifest')
check({x.attrib[ns + 'name'] for x in manifest.findall('uses-permission')} == {'android.permission.QUERY_ALL_PACKAGES'},
      'no extra source-manifest permissions')
for folder in ('mipmap-anydpi-v26', 'mipmap-anydpi-v33'):
    for icon in ('ic_launcher', 'ic_launcher_round'):
        doc = ET.parse(RES / folder / (icon + '.xml')).getroot()
        check(doc.tag == 'adaptive-icon' and doc.find('background') is not None and doc.find('foreground') is not None,
              'adaptive icon layer structure ' + folder + '/' + icon)
        if folder.endswith('33'):
            check(doc.find('monochrome') is not None, 'Android13 themed icon layer')
check('Q108,0 108,24' in read_utf8(RES / 'drawable/ic_focusweave.xml'), 'in-app logo has transparent rounded corners')

# Sibling tabs must slide, not fade through. Depth transitions are tested separately.
tab_branch = main[main.index('RouteMotion.TAB -> {'):main.index('RouteMotion.NONE ->', main.index('RouteMotion.TAB -> {'))]
check('slideInHorizontally(spatialSpec)' in tab_branch and 'slideOutHorizontally(spatialSpec)' in tab_branch,
      'sibling tabs have reciprocal full-width slide')
check('fadeIn(' not in tab_branch and 'fadeOut(' not in tab_branch,
      'tab page opacity does not flash during switching')
check('RouteMotion.tabSign(initialState.page, targetState.page' in tab_branch,
      'tab direction follows destination order')
check('Modifier.fillMaxSize().clipToBounds()' in main, 'sliding pages clipped to viewport')
check('Crossfade(targetState = route.depth' in main, 'same-level tab titles do not restart crossfade')

# All visible text resources use two complete locale catalogs and positional placeholders.
def catalog(folder):
    rows = {}
    for file in sorted((RES / folder).glob('*.xml')):
        doc = ET.parse(file).getroot()
        for item in doc:
            if item.tag not in ('string', 'plurals'):
                continue
            key = (item.tag, item.attrib['name'])
            check(key not in rows, 'unique resource: ' + folder + '/' + str(key))
            rows[key] = item
    return rows

zh = catalog('values')
en = catalog('values-en')
check(set(zh) == set(en), 'complete default/English visible string catalogs')

# Also enforce bilingual parity for Debug-only telemetry UI strings.
DBG_RES = ROOT / 'app/src/debug/res'
def dbg_catalog(folder):
    rows = {}
    for file in sorted((DBG_RES / folder).glob('*.xml')):
        doc = ET.parse(file).getroot()
        for item in doc:
            if item.tag not in ('string', 'plurals'):
                continue
            key = (item.tag, item.attrib['name'])
            check(key not in rows, 'unique debug resource: ' + folder + '/' + str(key))
            rows[key] = item
    return rows

dbg_zh = dbg_catalog('values')
dbg_en = dbg_catalog('values-en')
check(set(dbg_zh) == set(dbg_en) and len(dbg_zh) > 0, 'complete debug default/English string catalogs')
dbg_param = re.compile(r'%(\d+)\$([dsf])')
for key, source in dbg_zh.items():
    translated = dbg_en[key]
    check(sorted(dbg_param.findall(source.text or '')) == sorted(dbg_param.findall(translated.text or '')),
          'debug placeholder parity: ' + key[1])
check(not re.search(r'"[^"\n]*[\u4e00-\u9fff][^"\n]*"', dbg_ui_telemetry), 'no Chinese UI literal in DebugTelemetryBridge.kt')
for kind, name in re.findall(r'R\.(string|plurals)\.(\w+)', dbg_ui_telemetry):
    check((kind, name) in zh or (kind, name) in dbg_zh, 'debug resource exists: ' + name)
check(zh[('string', 'app_name')].text == '焦点织控', 'Chinese application name is single-language')
check(en[('string', 'app_name')].text == 'FocusWeave', 'English application name is single-language')
check(zh[('string', 'fw_brand')].text == '@string/app_name' and en[('string', 'fw_brand')].text == '@string/app_name',
      'launcher and toolbar use the same locale-owned name')
for key in ('rd_incoming_help', 'rd_outgoing_help', 'gd_gain_title', 'gd_transient_title'):
    check(not re.search('[A-Za-z]', zh[('string', key)].text or ''), 'ordinary Chinese headings do not concatenate English: ' + key)
param = re.compile(r'%(\d+)\$([dsf])')
for key, source in zh.items():
    translated = en[key]
    if key[0] == 'string':
        check(sorted(param.findall(source.text or '')) == sorted(param.findall(translated.text or '')),
              'placeholder parity: ' + key[1])
    else:
        a = {c.attrib['quantity']: c.text or '' for c in source}
        b = {c.attrib['quantity']: c.text or '' for c in translated}
        check('other' in a and 'other' in b, 'plural other fallback: ' + key[1])
        check(all(sorted(param.findall(v)) == sorted(param.findall(a['other'])) for v in list(a.values()) + list(b.values())),
              'plural positional contract: ' + key[1])
for p in ui_paths + data_paths:
    body = read_utf8(p)
    check(not re.search(r'"[^"\n]*[\u4e00-\u9fff][^"\n]*"', body), 'no Chinese UI literal: ' + p.name)
    check(not re.search(r'Text\(\s*"[^"\n]+"', body), 'no bare Text business phrase: ' + p.name)
    for kind, name in re.findall(r'R\.(string|plurals)\.(\w+)', body):
        check((kind, name) in zh and (kind, name) in en, 'resource exists: ' + p.name + '/' + name)
for path in (RES / 'drawable').glob('*.xml'):
    ET.parse(path)
check('autoMirrored="true"' in read_utf8(RES / 'drawable/ic_ui_back.xml'), 'directional back icon mirrors')
check('autoMirrored' not in read_utf8(RES / 'drawable/ic_focusweave.xml'), 'brand icon not blanket-mirrored')
print(f'PASS static source/resource contracts: {checks} checks; rendering, TalkBack, RTL/IME NOT RUN')
