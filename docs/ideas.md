# Ideas

Ideas worth remembering that are not on the roadmap (`07-roadmap.md`). An idea moves to the roadmap once it is
decided to pursue it. Numbers continue the roadmap's IDs.

- **#12 Edit the diagram, update the code.** Noted only (2026-11-29); not planned. Reverses D21 (read-only) and
  the "editing schemas or code" non-goal in `01-discovery-notes.md`, so it needs that decision first.
  - Edits change the Kotlin `@Entity` code; the diagram only updates after a rebuild rewrites the schema JSON.
  - Every schema change needs a `@Database` version bump plus `AutoMigration` (with `AutoMigrationSpec` for
    renames/deletes), or the app crashes at runtime.
  - Column edits are guesswork: `@Embedded`, superclasses, `@ColumnInfo(name)`, and `TypeConverter` types; the
    parser drops `fieldPath`.
  - Realistic first slice: annotation-only edits (add/remove index, drag to add a foreign key, change
    `onDelete` / `onUpdate`), each with a preview, one undo step, and an offer to bump the version.
  - Cheaper alternative: context-menu actions ("Add column…", "Add index…") that open the entity at the right spot.
