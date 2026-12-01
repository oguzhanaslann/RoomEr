# Roadmap ideas

Candidate features after 0.0.3, grouped by effort. Sizes are rough: easy = a few days, medium = about a week,
hard = several weeks. Numbers are stable IDs for discussion, not priorities.

## Easy

- **#7 Navigation both ways.** Class → table, next to the existing table → class.
  Decided (2026-11-23):
  - Table level only, both ways. No column ↔ field navigation, so the parser does not need Room's `fieldPath`.
  - Entry point: a gutter icon on `@Entity` / `@DatabaseView` classes only. No editor action or context-menu entry.
  - Kotlin first; Java support may follow later.
  - Clicking the icon opens the Room ER tool window (opening it if closed) and selects the table.
  - Table in several databases (e.g. per-variant folders): table → class needs nothing special (same class);
    class → table always asks the user which database to open.
  - No icon when the class's table is not in any loaded schema yet (e.g. a new entity before a rebuild).

  Spec decisions (2026-11-27, from the grilling session; the spec goes in `docs/08-spec-class-navigation.md`):
  - **Table list (Q1):** a new project-level service keeps a lookup of table/view name → databases, covering every
    database and variant (highest version only) plus the manually chosen schema folder. Built in the background
    (one folder walk + the existing parser, keeping only table/view names), rebuilt when `SchemaWatcher` reports a change, and the
    gutter icons are refreshed afterwards. The gutter-icon code only looks names up; it never reads files.
    No icons until the list is ready.
    - Built on first need (first Kotlin file with an `@Entity` shown), not on project open; the Room ER window
      keeps its own loading for now (merging the two is a later cleanup).
    - Rebuilt straight away when the manual schema folder changes or automatic discovery is restored (Q11).
  - **Broken database (Q12):** Room ER shows its usual error state; no extra pop-up from the icon.
  - **Chooser dismissed (Q13):** nothing happens; Room ER does not open.
  - **Chooser labels (Q14):** the database's short name plus variant, as in the Room ER switcher; full path on hover.
  - **Several classes, one table (Q15):** each gets the icon and leads to that table; no warning.
  - **FTS entities and views (Q16):** both get the icon.
  - **Schema version (Q2):** only the highest version of each database counts, the one the diagram shows.
  - **Name matching (Q3):** the reverse of table → class: `tableName` / `viewName` (constants included), otherwise
    the class name; exact match first, then ignoring case.
  - **Database chooser (Q4):** shown whenever more than one database has the table, even if the current one does;
    the current database is listed first. One database: go straight there.
  - **On arrival (Q5):** clear an active search filter; focus mode stays on and moves to the table; a collapsed
    table stays collapsed.
  - **Icon (Q6):** RoomEr's tool window icon on the class name line; tooltip "Show `books` in Room ER" (plus the
    database name when there is only one); switchable under Settings | Editor | Gutter Icons.
  - **Indexing (Q7):** no icon while the IDE is indexing.
  - **Kotlin only (Q8):** implemented with UAST, registered for Kotlin only, through an optional dependency on the
    Kotlin plugin so RoomEr still installs without it. Java later = one `plugin.xml` line plus tests.
  - **Room 2 and 3 (Q9):** both `androidx.room.*` and `androidx.room3.*` annotations.
  - **Spec file (Q10):** `docs/08-spec-class-navigation.md`, continuing the FR / AC numbering of `02-spec.md` and
    `04-acceptance-criteria.md`.
- **#4 Schema checks on the diagram.** Flag foreign keys without an index, nullable foreign keys, tables nothing
  links to, suspicious `onDelete` / `onUpdate`. The model already has foreign-key actions, indices and defaults.
- **#6 "Out of date" banner.** When an `@Entity` file is newer than the schema JSON, show "Schema is out of
  date – Rebuild" with a button.
- **#9 PNG / SVG export.** Paint the canvas to an image; DBML / PlantUML can follow the Mermaid generator's pattern.
- **#11 Export part of the diagram.** Copy / save as Mermaid with only the selected table and its neighbours
  (what focus mode shows) or only the tables matching the search. `MermaidGenerator` takes a `Database`, so it
  gets a filtered copy. Large diagrams are unreadable on GitHub; PR descriptions usually need 3–5 tables.
- **#5 Set-up quick fix.** Detect Room in Gradle without `schemaDirectory` and offer to add the `room { }` /
  `room3 { }` block or the KSP argument (`.kts` and Groovy).

## Medium

- **#3 Generate `@Relation` classes and JOIN queries.** From two selected tables or a junction table, write the
  Kotlin `data class` with `@Embedded` / `@Relation` / `@Junction`, or a `SELECT … JOIN` along the foreign-key path.
- **#1 Schema history and diff.** Version picker over all `<n>.json` files; "compare to version N" colours added,
  removed and changed tables, columns and foreign keys.
- **#8 Tools for large databases.** Minimap, focus depth N, hidden tables / saved subsets, colour by group,
  shortest path between two tables.

## Hard

- **#2 Migration helper** (needs #1). Flag risky changes (dropped columns, renames needing `AutoMigrationSpec`,
  new `NOT NULL` without default) and draft a `Migration(n, n+1)` with SQL, including SQLite table rebuilds.
- **#10 Beyond Android Studio.** IntelliJ IDEA + Kotlin Multiplatform layouts; a CLI / GitHub Action built on the
  UI-free `parser` and `export` modules that posts a Mermaid schema diff on PRs.
  Quick wins anytime: finish the Marketplace listing, add the recorded demo as a README GIF.

  CLI decisions (2026-11-29, from the grilling session; spec in `docs/09-spec-cli.md`):
  - **v1 = `check` + `export`** only. `diff` and lint are dropped from this feature; IntelliJ IDEA / KMP stays later.
  - **Distribution:** a runnable fat jar (`roomer-cli-<version>.jar` + `.sha256`) on GitHub Releases. GitHub Action,
    Gradle plugin and Docker are deferred.
  - **Same repo, same version** as the plugin; one tag releases both. First release with the CLI: **0.1.0**.
  - **Modules:** new `:cli` (Clikt) and new UI-free `:discovery` (path rules moved out of the plugin, shared by both).
    The CLI uses `model`, `parser`, `export`, `discovery`; not `layout` / `render` (Mermaid only, no images).
  - **Input:** project folder (plugin's rules, latest version), database folder, or a single `.json` (exact file,
    any version). `check` reads the latest version only.
  - **Output:** one file per database in `--output DIR` (full name, variant/location added on clashes), or `--stdout`
    for exactly one database; `--format mmd|md`. Never deletes files.
  - **Exit codes:** 0 OK, 1 broken schema, 2 usage/input error incl. "no schemas found" (linter convention).
  - **Java 17** floor for the CLI and shared modules (`-Xjdk-release=17`). No network calls.
  - **Tests:** discovery move as its own commit, folder-walk tests, in-process command tests, golden/determinism
    tests, jar-contents check, Java 17 smoke test on ubuntu + windows, plugin regression. README gets a CLI section
    with a GitHub Actions example.

## Ideas, not planned

Raw ideas that are not on the roadmap live in `ideas.md`.

## Suggested order

Easy group first (one or two releases), then #1, then #2 on top of it.
