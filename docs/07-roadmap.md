# Roadmap ideas

Candidate features after 0.0.3, grouped by effort. Sizes are rough: easy = a few days, medium = about a week,
hard = several weeks. Numbers are stable IDs for discussion, not priorities.

## Easy

- **#7 Navigation both ways.** Gutter icon / "Show in Room ER" action on `@Entity` and `@DatabaseView` classes
  that selects the table in the diagram; clicking a column jumps to its field. Room's JSON has a `fieldPath`
  per column (e.g. `authorId`, `address.street` for `@Embedded`), but the parser does not keep it yet.
- **#4 Schema checks on the diagram.** Flag foreign keys without an index, nullable foreign keys, tables nothing
  links to, suspicious `onDelete` / `onUpdate`. The model already has foreign-key actions, indices and defaults.
- **#6 "Out of date" banner.** When an `@Entity` file is newer than the schema JSON, show "Schema is out of
  date – Rebuild" with a button.
- **#9 PNG / SVG export.** Paint the canvas to an image; DBML / PlantUML can follow the Mermaid generator's pattern.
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

## Suggested order

Easy group first (one or two releases), then #1, then #2 on top of it.
