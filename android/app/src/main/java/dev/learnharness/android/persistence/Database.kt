package dev.learnharness.android.persistence

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The one on-device database. DESIGN.md § 2 explains the choices:
 *
 *  - WAL journal mode; `synchronous=FULL` so a committed chat/usage/resume
 *    barrier survives power loss (the fs stores only fsync the temp file,
 *    src/store/atomic-write.ts:14-16).
 *  - foreign_keys=ON is set explicitly: chat children must cascade with their
 *    record, and Room does not promise the pragma for every connection.
 *  - single process: no enableMultiInstanceInvalidation(). Add it only if a
 *    plugin or worker ever gets its own process.
 *  - exportSchema = true: schema JSON is versioned with the app so Room
 *    migrations in later PRs can be written and tested.
 */
@Database(
	entities = [
		ChatRecordEntity::class,
		ChatMessagePartEntity::class,
		ChatTurnEntity::class,
		ChatExtractionEntity::class,
		ChatImageEntity::class,
		ChatImagePartEntity::class,
		ChatSideThreadEntity::class,
		ChatSideMessageEntity::class,
		JobEntity::class,
		GraphNodeEntity::class,
		GraphNodeAliasEntity::class,
		GraphNodeProvenanceEntity::class,
		GraphChainEntity::class,
		GraphChainPremiseEntity::class,
		GraphChainProvenanceEntity::class,
		GraphCheckpointEntity::class,
		GraphCoverageEntity::class,
		GraphSourceEntity::class,
		GraphPositionEntity::class,
		GraphRenderSettingsEntity::class,
		SettingsRecordEntity::class,
		ThemeEntity::class,
		PromptOverrideEntity::class,
		SourceOrganizationEntity::class,
		PluginAgentRecordEntity::class,
		PluginTaskRecordEntity::class,
		AuthEntryEntity::class,
		MetaEntity::class,
		ImportMarkerEntity::class,
		ImportFailureEntity::class,
	],
	version = 1,
	exportSchema = true,
)
abstract class LearnharnessDatabase : RoomDatabase() {
	abstract fun chatDao(): ChatDao
	abstract fun graphDao(): GraphDao
	abstract fun jobDao(): JobDao
	abstract fun settingsDao(): SettingsDao
	abstract fun themeDao(): ThemeDao
	abstract fun promptOverrideDao(): PromptOverrideDao
	abstract fun sourceOrganizationDao(): SourceOrganizationDao
	abstract fun pluginAgentDao(): PluginAgentDao
	abstract fun pluginTaskDao(): PluginTaskDao
	abstract fun authDao(): AuthDao
	abstract fun metaDao(): MetaDao
	abstract fun importDao(): ImportDao

	companion object {
		const val NAME = "learnharness.db"

		fun open(context: Context): LearnharnessDatabase =
			Room.databaseBuilder(context, LearnharnessDatabase::class.java, NAME)
				.setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
				.addCallback(object : RoomDatabase.Callback() {
					override fun onOpen(db: SupportSQLiteDatabase) {
						db.execSQL("PRAGMA foreign_keys = ON")
						db.execSQL("PRAGMA synchronous = FULL")
					}
				})
				.build()
	}
}
