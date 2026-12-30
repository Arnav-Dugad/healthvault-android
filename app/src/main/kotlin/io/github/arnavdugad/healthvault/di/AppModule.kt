package io.github.arnavdugad.healthvault.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.arnavdugad.healthvault.data.db.HealthDb
import io.github.arnavdugad.healthvault.security.Keys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton fun scope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides @Singleton fun database(@ApplicationContext context: Context, keys: Keys): HealthDb {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, HealthDb::class.java, Keys.DB_NAME)
            .openHelperFactory(SupportOpenHelperFactory(keys.database(), null, true))
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(*HealthDb.MIGRATIONS).addCallback(HealthDb.MARKS).build()
    }
    @Provides fun profiles(db: HealthDb) = db.profiles()
    @Provides fun documents(db: HealthDb) = db.documents()
    @Provides fun labs(db: HealthDb) = db.labs()
    @Provides fun care(db: HealthDb) = db.care()
    @Provides fun money(db: HealthDb) = db.money()
    @Provides fun search(db: HealthDb) = db.search()
    @Provides fun dump(db: HealthDb) = db.dump()
}
