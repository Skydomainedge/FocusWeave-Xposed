> [!NOTE]
> **历史归档文件**（原 `docs/UI_BROWNFIELD_CONTRACT.md`）：`preview.5` 编码前内部冻结合同。当前现行 UI 架构规范请见 [UI_ARCHITECTURE.md](../zh/UI_ARCHITECTURE.md)。

# FocusWeave UI brownfield reconstruction contract

Mode B Brownfield with explicit full UI redesign. Frozen root MaterialExpressiveTheme, repository singleton and immediate-save semantics; root route owns page:Int / selected:String? / sources:Boolean and normal BackHandler sequence. No Nav library/Gradle/SDK/permissions/backend/scope/schema/UID rules changes. Existing source backed up before changes. UI modifications allowed throughout selected MainActivity/content subtree, not audio logic.

## Baseline / source receipt

Orchestrator M3E-ORCH-V1-20261202-97061e5bfd0e; installed expert v2 M3E-V2-20261202-S5-C14-436903cdc170. Target Kotlin2.4.21/Compose1.12/Material3 1.5.0 compile37 min32. Official public theme APIs; no new dependency. Referenced standards read lazily: visual-and-layout, ux-flows-and-hci, i18n-and-l10n, Android resource template/usage, component-recipes, motion-and-morph. Only usage-level opt-in; no filewide expressive opt-in.

## Design product choices (not invented official tokens)

Theme roles instead of literal colors; stock typography and shapes. Page margins 20dp (compact)/32dp(wide), group spacing24, inner16, row min64, icons24 (app48), list gap2 in grouped surface, max readable width840. All these are product decisions, interaction >=48dp backed SRC:touch-target-minimum. Content-driven heights, long error wrap, identity label ellipsis2 with package full available. No decorative border/shadow/everything card. Hero one primaryContainer tonal surface with status icon and text, no fake sound wave or endless morph. Content surfaces group real settings; plain help sections. No custom springs/timings/haptic.

Visual: quiet expressive utility, brand interwoven vector retained. Overview one local-control hero, active configured counts, concise framework connectivity, expandable technical section for SDK/scope/revision/commit/user scope. Exact distinction locally enabled vs framework received vs audio actual; never show Hook running unknown (user removed). Apps grouped list with app icon/name/package/UID/rule summary, search, configured count and system visibility. Details compact identity block, incoming/outgoing separate settings groups, duck radio, source count entry; long technical safety text in concise notice/disclosure not repeated card walls. Source picker immediate-save rows with checkboxes/name/pkgUID and cap32, explicit no-results/retry; empty source means all eligible, never wrong all selected representation. Help three getting-started steps + behavior definitions + limits/caution, parameters accessible.

Root two branches keep route data: compact NavigationBar three current destinations, optional NavigationRail only wide real available width >=840dp (product breakpoint); no duplicate page state. Header stock TopAppBar icon back/refresh >=48. Three destinations labels Overview/Apps/Guide resource localized. Root saveable page/selected/sources plus per-list query and system toggles; root remembered LazyListState for overview/apps/detail/sources/help, so switching route doesn't reset lists. Back if IME visible first hides/clears keyboard focus; next source->detail->list. Content takes Scaffold insets once + imePadding at owner. Refresh is same repository.refresh action. No fake percentage. Existing API37 experimental control stays accessible in technical section; default unchanged.

## Resources

Default language Chinese (existing audience), values-en full English translations for new UI. Every user-visible action/status/description/error in Android XML with positional placeholders, counts via plurals with both count arguments. Package/UID treated bidi-unicodeWrap where appropriate; no blanket mirror icons; back/chevron autoMirrored, brand/settings non-directional. Stable resource name prefixes by ownership: common fw_, overview ov_, apps al_, detail rd_, sources sp_, guide gd_, data dt_. No Android Viewmodel/repository serialization changes. Backend exception input message not raw media; localize wrappers only. Numeric dimension constants are product choices not official tokens.

## Collaboration / API contracts

Common file ui/components/WeaveComponents.kt package io.github.focusweave.ui.components exposes:
- @Composable fun PageTitle(title:String, subtitle:String?=null)
- @Composable fun SectionTitle(title:String, supporting:String?=null)
- @Composable fun SettingSwitch(title:String, description:String, checked:Boolean, enabled:Boolean=true, onChange:(Boolean)->Unit)
- @Composable fun ChoiceRow(title:String, description:String, selected:Boolean, enabled:Boolean=true, onClick:()->Unit)
- @Composable fun Notice(title:String, body:String, isError:Boolean=false, onRetry:(()->Unit)?=null)
- @Composable fun AppAvatar(app:InstalledApp, size:Dp=48.dp)
- @Composable fun appBlockReason(app:InstalledApp):String? (localized UI mapping no Models change)
- @Composable fun MetaRow(label:String,value:String)
- @Composable fun SearchField(value:String,onChange:(String)->Unit,label:String)
- @Composable fun StateNotices(state:UiState,onRefresh:()->Unit)
- @Composable fun GroupSurface(content:@Composable ColumnScope.()->Unit)
No filewide optin. Overloads/default modifiers allowed not breaking above contract.

Screens package io.github.focusweave.ui.screens:
OverviewScreen(state:UiState,repository:FocusRepository,listState:LazyListState,onOpenApps:()->Unit)
GuideScreen(listState:LazyListState)
AppsScreen(state,repository,listState,query,onQuery,showSystem,onShowSystem,onOpen:(String)->Unit)
RuleDetailScreen(state,app,repository,listState,onSources:()->Unit)
SourcesScreen(state,app,repository,listState,query,onQuery,showSystem,onShowSystem)
All @Composable, existing data types. MainActivity hosts pages and only nav, theme unchanged.

## Test/acceptance

Freeze hook/**, policy/**, META-INF, manifest, build dependency lines, Snapshot/Rule encoding. Source tests must test public intent contracts not old function private text. Unit tests source!=rendering; build and APK static separately. No probe reintroduction. Device visual/font2x/RTL/IME/return/dark screenshots are NOT RUN unless actually executed. No automatic installation or manager/scope/reboot. Next artifact 2.0.0-preview.5 version20004; same certificate.
