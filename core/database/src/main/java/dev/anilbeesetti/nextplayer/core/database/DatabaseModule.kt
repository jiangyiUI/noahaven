package dev.anilbeesetti.nextplayer.core.database

import android.content.Context
import androidx.room.Room
import org.koin.core.annotation.Module
import org.koin.core.annotation.Single

@Module(includes = [DaoModule::class])
class DatabaseModule {

    @Single
    fun provideMediaDatabase(context: Context): MediaDatabase = Room.databaseBuilder(
        context = context,
        klass = MediaDatabase::class.java,
        name = MediaDatabase.DATABASE_NAME,
    ).apply {
        addMigrations(
            MediaDatabase.MIGRATION_1_2,
            MediaDatabase.MIGRATION_2_3,
            MediaDatabase.MIGRATION_3_4,
            MediaDatabase.MIGRATION_4_5,
            MediaDatabase.MIGRATION_5_6,
            MediaDatabase.MIGRATION_6_7,
            MediaDatabase.MIGRATION_7_8,
            MediaDatabase.MIGRATION_8_9,
            MediaDatabase.MIGRATION_9_10,
            MediaDatabase.MIGRATION_10_11,
            MediaDatabase.MIGRATION_11_12,
            MediaDatabase.MIGRATION_12_13,
            MediaDatabase.MIGRATION_13_14,
            MediaDatabase.MIGRATION_14_15,
            MediaDatabase.MIGRATION_15_16,
            MediaDatabase.MIGRATION_16_17,
            MediaDatabase.MIGRATION_17_18,
            MediaDatabase.MIGRATION_18_19,
            MediaDatabase.MIGRATION_19_20,
            MediaDatabase.MIGRATION_20_21,
            MediaDatabase.MIGRATION_21_22,
            MediaDatabase.MIGRATION_22_23,
            MediaDatabase.MIGRATION_23_24,
            MediaDatabase.MIGRATION_24_25,
            MediaDatabase.MIGRATION_25_26,
            MediaDatabase.MIGRATION_26_27,
            MediaDatabase.MIGRATION_27_28,
        )
        // 关键防御：
        // - 升级（旧 schema → 新 schema）时缺 migration 就硬崩阻止启动，
        //   绝对不能悄悄清空数据让用户身败名裂。
        // - 降级（新装回旧版本）才允许 destructive。
        fallbackToDestructiveMigrationOnDowngrade()
    }.build()
}
