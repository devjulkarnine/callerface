package app.callerface.di

import android.content.Context
import androidx.room.Room
import app.callerface.BuildConfig
import app.callerface.core.model.LookupSource
import app.callerface.data.db.BlockRuleDao
import app.callerface.data.db.CallEventDao
import app.callerface.data.db.CallerCacheDao
import app.callerface.data.db.CallerFaceDatabase
import app.callerface.data.db.ContactDao
import app.callerface.data.prefs.SettingsStore
import app.callerface.data.source.MeSource
import app.callerface.data.source.RapidEyeconSource
import app.callerface.data.source.RootMediaSource
import app.callerface.data.source.SkipCallsSource
import app.callerface.data.source.TellowsSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CallerFaceDatabase =
        Room.databaseBuilder(context, CallerFaceDatabase::class.java, CallerFaceDatabase.NAME)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideCallerCacheDao(db: CallerFaceDatabase): CallerCacheDao = db.callerCacheDao()

    @Provides
    fun provideBlockRuleDao(db: CallerFaceDatabase): BlockRuleDao = db.blockRuleDao()

    @Provides
    fun provideCallEventDao(db: CallerFaceDatabase): CallEventDao = db.callEventDao()

    @Provides
    fun provideContactDao(db: CallerFaceDatabase): ContactDao = db.contactDao()
}

@Module
@InstallIn(SingletonComponent::class)
object LookupModule {

    @Provides
    @Singleton
    fun provideSkipCallsSource(
        http: app.callerface.data.remote.HttpGateway,
    ): SkipCallsSource = SkipCallsSource(http, BuildConfig.SKIPCALLS_BASE_URL)

    @Provides
    @Singleton
    fun provideTellowsSource(
        http: app.callerface.data.remote.HttpGateway,
    ): TellowsSource = TellowsSource(http, BuildConfig.TELLOWS_BASE_URL, BuildConfig.TELLOWS_PARTNER_KEY)

    @Provides
    @Singleton
    fun provideMeSource(
        http: app.callerface.data.remote.HttpGateway,
        settingsStore: SettingsStore,
    ): MeSource = MeSource(http, BuildConfig.ME_BASE_URL) {
        settingsStore.snapshot().meAccessToken
    }

    @Provides
    @Singleton
    fun provideRapidEyeconSource(
        http: app.callerface.data.remote.HttpGateway,
        settingsStore: SettingsStore,
    ): RapidEyeconSource = RapidEyeconSource(http, RAPID_HOST) {
        settingsStore.snapshot().rapidApiKey
    }

    @Provides
    @Singleton
    fun provideRootMediaSource(): RootMediaSource = RootMediaSource()

    @Provides
    @Singleton
    fun provideMeAuthenticator(
        http: app.callerface.data.remote.HttpGateway,
    ): app.callerface.data.source.MeAuthenticator =
        app.callerface.data.source.MeAuthenticator(http, BuildConfig.ME_BASE_URL)

    /**
     * Every source, in the order the engine will consider them.
     *
     * The engine sorts by trust at query time; this list only fixes membership.
     */
    @Provides
    @Singleton
    fun provideLookupSources(
        skipCalls: SkipCallsSource,
        tellows: TellowsSource,
        me: MeSource,
        rapidEyecon: RapidEyeconSource,
        rootMedia: RootMediaSource,
    ): List<@JvmSuppressWildcards LookupSource> = listOf(
        me,
        rapidEyecon,
        tellows,
        skipCalls,
        rootMedia,
    )

    private const val RAPID_HOST = "caller-id-social-search-eyecon.p.rapidapi.com"
}
