# RoomEr – Specification: Class → Table Navigation

Status: draft for implementation · Roadmap item #7 (`07-roadmap.md`) · Extends `02-spec.md` (FR-33)

## 1. Overview
Today RoomEr navigates one way: from a table in the diagram to its `@Entity` / `@DatabaseView` class (FR-33).
This spec adds the reverse direction: a gutter icon on a Kotlin entity or view class that opens the **Room ER**
tool window with that class's table selected.

Navigation is at table level only, in both directions. Numbering continues from `02-spec.md` (FR-43+),
`03-user-stories.md` (US-25) and `04-acceptance-criteria.md` (AC-25.x).

## 2. Scope

**In scope**
- A gutter icon on Kotlin classes annotated with `@Entity` or `@DatabaseView`, from Room 2 (`androidx.room`) or
  Room 3 (`androidx.room3`). FTS entities (`@Entity` + `@Fts3` / `@Fts4`) are included, since they are `@Entity` classes.
- A project-wide table list (table/view name → databases) that the icon reads from, independent of the tool window.
- Opening the tool window, choosing the database and selecting the table on click.

**Out of scope**
- Column ↔ field navigation in either direction. The parser does not need Room's per-column `fieldPath`.
- An editor action, a context-menu entry or a keyboard shortcut. The icon is the only entry point.
- Java classes. The design must allow adding them later (§6.2), but they are not registered in this release.
- An icon on `@Database` classes.
- Moving the Room ER window's own loading onto the new table list. That is a later cleanup.

## 3. Architecture

```
SchemaDiscovery ──► SchemaParser ──► TableIndex (project service)  ◄── SchemaWatcher (own instance)
                                         │  name → [DiscoveredDatabase]
                                         ▼
Kotlin file ──► UAST ──► TableNameRule ──► RoomErLineMarkerProvider ──► click ──► NavigationRequest
                                                                                     │
                                                       RoomErProjectService (pending request)
                                                                                     ▼
                                                                    RoomErPanel.show(databaseId, table)
```

| Part | Responsibility | New / existing |
|------|----------------|----------------|
| `TableIndex` | Project service. Builds and holds the table list, rebuilds it on change, refreshes gutter icons | new |
| `TableNameRule` | Single source for "class → table name": shared by both navigation directions | new, extracted from `EntityResolver` |
| `RoomErLineMarkerProvider` | Kotlin gutter icon via UAST; reads `TableIndex` only | new |
| `EntityResolver` | Table → class (FR-33). Uses `TableNameRule` for the name | existing, refactored |
| `RoomErProjectService` | Holds a pending navigation request until the panel can apply it | existing, extended |
| `RoomErPanel` | Gains a public `show(databaseId, tableName)` entry point | existing, extended |
| `SchemaDiscovery`, `SchemaParser`, `SchemaWatcher` | Reused as they are | existing |

## 4. Functional requirements

### 4.1 Table list
- **FR-43** A project-level `TableIndex` maps each table and view name to the databases that contain it. It covers
  every discovered database, including per-variant folders and the manually chosen schema folder
  (`RoomErState.schemaFolderUrl`). Only the highest version of each database counts (FR-02), the one the diagram shows.
- **FR-44** The list is built with the existing `SchemaDiscovery` and `SchemaParser`, so table and view names are
  exactly the ones the diagram shows. A database whose file fails to parse contributes no names. Its tables get no icon.
- **FR-45** The list is built in the background on first need: the first time the gutter-icon provider asks for it.
  Nothing is built at project open, so projects without Room do no extra work.
- **FR-46** The list is rebuilt when:
  - its own `SchemaWatcher` instance reports a change (schema files written by a build, Gradle sync changing
    content roots), or
  - the user picks a folder with "Choose schema folder…" or returns to automatic discovery.
- **FR-47** After every build or rebuild, the service asks the editor to re-run highlighting, so icons appear and
  disappear without the user editing the file.
- **FR-48** Database identity is `DiscoveredDatabase.id` (the schema folder path). The table list and the Room ER
  window both run `SchemaDiscovery` with the same `schemaFolderUrl`, so their ids for the same database match.

### 4.2 Table name rule
- **FR-49** A class's table name is worked out by one shared rule, used by both directions:
  1. the annotation's `tableName` (for `@Entity`) or `viewName` (for `@DatabaseView`), including references to
     constants (`tableName = BOOKS_TABLE`);
  2. otherwise the class's simple name.
- **FR-50** A name is looked up in the table list exactly first, then ignoring case. This matches FR-33 and SQLite's
  case-insensitive names.

### 4.3 Gutter icon
- **FR-51** The icon appears on the line of the class name of a Kotlin class annotated with `androidx.room.Entity`,
  `androidx.room3.Entity`, `androidx.room.DatabaseView` or `androidx.room3.DatabaseView`, when its table name
  (FR-49) is in the table list.
- **FR-52** There is no icon when:
  - the table list is not built yet;
  - the table is not in any database (for example a new entity before a rebuild);
  - the IDE is indexing.
- **FR-53** The icon is RoomEr's tool window icon. Its tooltip is "Show `<table>` in Room ER". When exactly one
  database has the table, the tooltip also names that database.
- **FR-54** The icon can be switched off under **Settings | Editor | Gutter Icons**, listed as "Room ER table".
- **FR-55** When several classes map to the same table (for example in different modules), each gets the icon
  and each leads to that table. No duplicate warning is shown.

### 4.4 Click behaviour
- **FR-56** Clicking the icon when exactly one database has the table goes straight to that database.
- **FR-57** When more than one database has the table, a chooser lists them every time, even if the Room ER window
  already shows one of them. The database currently shown in Room ER, if listed, comes first. Each entry shows
  `DiscoveredDatabase.label` (simple class name, with the variant where there is one), and the full schema file
  path appears on hover. Closing the chooser without a choice (Esc, clicking away) does nothing: Room ER does not open.
- **FR-58** Once a database is chosen, RoomEr:
  1. opens and activates the Room ER tool window, creating its content if it was never opened;
  2. switches to the chosen database if another one is shown;
  3. clears an active search filter;
  4. selects the table and centres it. If focus mode is on, it stays on and moves to the table (existing
     `DiagramCanvas.select` behaviour). A collapsed table stays collapsed.
- **FR-59** Hand-off to a window that is not ready: the click stores one pending request (`databaseId`, `tableName`)
  in `RoomErProjectService`. A newer click replaces it. The panel applies the request when the load of that
  database finishes, then clears it. If the panel is already showing that database, the request is applied straight away.
- **FR-60** If the chosen database fails to load (broken schema file), the Room ER window shows its usual error state
  (FR-41) and the pending request is dropped. The icon shows no extra pop-up.
- **FR-61** If the table is no longer in the loaded database (the schema changed between the icon being drawn and
  the click), the database is shown with nothing selected.

## 5. UX summary

| Situation | Result |
|-----------|--------|
| Kotlin `@Entity` whose table is in one database | Icon; click → Room ER, that database, table selected |
| Table in several databases / variants | Icon; click → chooser (current database first) → Room ER |
| Chooser dismissed | Nothing happens |
| New entity, not rebuilt yet | No icon until the build writes the schema |
| IDE indexing | No icon until indexing finishes |
| Room ER never opened | Window opens, loads, then selects the table |
| Chosen database's file is broken | Room ER shows its usual error message |
| Java `@Entity` | No icon in this release |

## 6. Technical approach

### 6.1 Line marker
- Implement a `LineMarkerProviderDescriptor` with the name from FR-54, so the platform lists it under Gutter Icons.
- Return a marker only for the leaf element of the class name identifier, never the class element.
  The platform requires markers on leaf elements for correct and fast highlighting.
- Use UAST: find the `UClass` for the identifier (`getUParentForIdentifier`), read the annotation with
  `findAnnotation(<fqn>)` and the name attribute with UAST evaluation. Evaluation also resolves constant references.
- The provider is not `DumbAware`, so the platform doesn't run it while indexing (FR-52).
- The provider never reads files or waits. It only looks names up in the table list. If the list is missing,
  it asks for a build (FR-45) and returns no marker.

### 6.2 Kotlin-only registration
- The provider is declared in an optional config file, `roomer-kotlin.xml`, loaded through
  `<depends optional="true" config-file="roomer-kotlin.xml">org.jetbrains.kotlin</depends>`. RoomEr still installs
  and works without the Kotlin plugin.
- The provider is registered with `language="kotlin"`.
- K2 mode: declare K2 support (`<supportsKotlinPluginMode supportsK2="true"/>` in the `org.jetbrains.kotlin`
  namespace) in that optional file. Without it, the Kotlin part is skipped in K2 mode, which is the default in
  current Android Studio. During implementation, confirm the exact placement against the platform documentation
  for the targeted build.
- Adding Java later means one more registration with `language="JAVA"`, plus tests. The provider code is language-neutral through UAST.

### 6.3 Shared name rule
- `TableNameRule` takes the annotation name attribute and the class simple name. It is used by `EntityResolver`
  (table → class) and the line marker (class → table), so the two directions can't disagree.
- `EntityResolver` keeps its Java PSI path, which sees Kotlin through light classes. Only the naming logic moves.

### 6.4 Threading and state
- The table list is an immutable map published through a volatile field. Highlighting reads it from background
  threads without locks.
- Build and rebuild run in a background read action, off the EDT. They can be cancelled, and a newer rebuild
  replaces a running one. The watcher's debounce already merges bursts of changes.
- Highlighting is refreshed with `DaemonCodeAnalyzer.restart()` after the new map is published.
- The pending navigation request (FR-59) is only touched on the EDT.

## 7. Non-functional requirements
- **NFR-09 Highlighting cost** The line marker does no file access and no project-wide search. Its work per class is
  one annotation lookup and one map lookup.
- **NFR-10 Background cost** Building the table list is one folder walk plus one parse per database. A project with
  10 databases and 100 tables each builds in under 1 s on reference hardware (NFR-01).
- **NFR-11 Optional Kotlin** With the Kotlin plugin disabled, RoomEr loads without errors and everything else works.
- **NFR-12 Read-only** The feature writes no project files (NFR-04). The only state is in memory.
- **NFR-13 Compatibility** Works in K1 and K2 Kotlin modes in the supported Android Studio builds (NFR-02).
  The plugin verifier stays clean.

## 8. Error and edge cases
| Case | Behaviour |
|------|-----------|
| `tableName` refers to a constant in another file | Resolved by UAST evaluation (FR-49) |
| `tableName` cannot be evaluated (e.g. a non-constant expression) | Fall back to the class name |
| Database folder exists but holds no valid files | Contributes no names (FR-44) |
| Table and view share a name across databases | Each database is listed in the chooser |
| Schema changes while the chooser is open | The choice is applied to the current load; FR-61 if the table is gone |
| Tool window closed by the user before the load finishes | The pending request is dropped when the panel is disposed |
| Project closes during a rebuild | The rebuild is cancelled with the service's scope |

## 9. User story and acceptance criteria

| ID | Story | Priority | Covers |
|----|-------|----------|--------|
| US-25 | As a **Dev** reading an entity class, I want to jump to its table in the diagram, so that I can see its relationships without searching for it. | P1 | FR-43–FR-61, NFR-09–NFR-13 |

**US-25 Class → table navigation**
- AC-25.1 Given a Kotlin `@Entity(tableName = "books") class Book` and a built schema containing `books`, then a
  Room ER icon appears on the `class Book` line.
- AC-25.2 Given an entity without `tableName`, then the icon appears when a table named after the class exists,
  matched exactly first and then ignoring case.
- AC-25.3 Given `tableName = BOOKS` where `BOOKS` is a `const val`, then the icon appears for that table.
- AC-25.4 Given `@DatabaseView`, an FTS `@Entity`, Room 2 or Room 3 annotations, then the icon appears in each case.
- AC-25.5 Given a new entity not yet in any schema, then no icon appears. After a build writes the schema, the icon
  appears without editing the file.
- AC-25.6 Given the table is in one database, when I click the icon, then Room ER opens with that database and the
  table selected and centred. This also works when Room ER has never been opened in the session.
- AC-25.7 Given the table is in two databases, when I click the icon, then a chooser lists both with the current
  database first. Picking one shows that database with the table selected. Pressing Esc does nothing.
- AC-25.8 Given an active search filter, then it is cleared. Given focus mode, then it stays on and moves to the
  table. Given the table is collapsed, then it stays collapsed.
- AC-25.9 Given the chosen database's schema file is broken, then Room ER shows its usual error state and no other
  pop-up appears.
- AC-25.10 Given "Choose schema folder…" points to another folder, then the icons update to match it.
- AC-25.11 Given the icon is switched off under Settings | Editor | Gutter Icons, then no icon appears.
- AC-25.12 Given a Java `@Entity`, then no icon appears (this release).
- AC-25.13 Given the Kotlin plugin is disabled, then RoomEr loads and the diagram works.
- AC-25.14 Table → class (FR-33) and class → table agree on every name in the test fixtures: same rule, same result.

## 10. Testing strategy
| Layer | Approach |
|-------|----------|
| `TableNameRule` | Unit tests: explicit name, constant, missing name, case-insensitive match |
| `TableIndex` | Platform tests: several databases, variant folders, manual folder, broken file, rebuild on change |
| Line marker | Platform tests with Kotlin fixtures and Room 2 / Room 3 annotation stubs. Needs `bundledPlugin("org.jetbrains.kotlin")` in the test setup, with K2 mode on |
| Click / hand-off | Platform tests for the pending request: window not created, already showing, other database, dismissed chooser, broken database |
| Manual | `samples/room3-app` and `samples/demo-music` in the sandbox IDE (`runIde`), K2 mode, light and dark themes |

## 11. Traceability
Add US-25 to `03-user-stories.md` and FR-43–FR-61 / AC-25.x to the traceability and status tables
(`05-implementation-status.md`) when implementation starts.
