# 0060. Design system and app shell: fixed Material 3 theme, Navigation 3, one back stack

- Status: proposed
- Date: 2026-12-16
- Step: 2.0b

## Context

Phase 2 feature lanes (2A to 2F) build screens in parallel. They need one theme, one navigation graph and a few
shared components first, so their screens look alike and their routes do not collide. The UI lives in `:shared`
with Compose Multiplatform (ADR 0002, 0011).

## Options considered

1. Colour: Android dynamic colour (wallpaper-based) or a fixed brand scheme.
2. Navigation: Navigation 2 for Compose (string routes, `NavController`), Navigation 3 (the back stack is a list the
   app owns), or a hand-rolled back stack.
3. Icons: `material-icons-core`, `material-icons-extended`, or Material Symbols path data inline.
4. Strings: Compose resources now, or plain constants until a second language is needed.

## Decision

- **Colour:** fixed light and dark Material 3 schemes, tonal-spot variant (2021 spec), generated with
  material-color-utilities from one seed, `#2F6D5F` (a muted teal-green), in `ui/theme/Color.kt`. No dynamic colour:
  screenshots and contrast checks then hold on every phone. The theme follows the system dark setting. The launch
  window background (`androidApp` `themes.xml`) repeats the two surface colours so the app does not flash.
- **Type and shape:** the default Material 3 type scale on the platform font (Roboto) and default shapes. Amounts use
  tabular figures (`tnum`) so they line up.
- **Navigation:** Navigation 3, JetBrains multiplatform build (`org.jetbrains.androidx.navigation3:navigation3-ui`
  1.2.0). One back stack (`Navigator`) of `Route` values, a sealed `@Serializable` type, saved with
  `rememberSaveable` as JSON. Overview is always the root. Selecting a tab clears the previous tab's history;
  Back from any tab returns to Overview and then leaves the app. Pushing a tab is refused.
- **Graph:** tabs Overview, Expenses, Budgets, Settings in a navigation bar; pushed screens Expense detail,
  Add/Edit expense, Scan, Google Pay capture (notification access). All empty; lanes fill them. Screens take
  callbacks, never the navigator.
- **Components** (`ui/components`): `ScreenScaffold` (top app bar with a heading title and Back), `EmptyState`,
  `SectionHeader` (heading), `AmountText`, `ExpenseRow`, `NavigationRow`. Amount formatting stays with the money
  type of step 2.0a; components take formatted strings.
- **Icons:** eight Material Symbols (Outlined, Apache 2.0) as inline path data in `TillrollIcons`. Core icons lack
  receipt and chart symbols; the extended set adds thousands of classes.
- **Strings:** English constants in `ui/Strings.kt`, ready to move to Compose resources when a second language comes.

## Consequences

- Lanes add a `Route`, an `entry` in `TillrollApp` and a screenshot case; Expense ids are strings until 2.0a fixes
  the id type.
- A saved back stack that no longer decodes (a renamed route) restores to a fresh Overview instead of crashing.
- Changing a colour means regenerating both schemes from the seed and re-recording every screenshot (ADR 0061).
- ViewModels per screen, when lanes need them, come from `lifecycle-viewmodel-navigation3`'s entry decorator.
