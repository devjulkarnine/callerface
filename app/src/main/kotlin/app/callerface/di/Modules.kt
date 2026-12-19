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
    fun provideRootShell(): app.callerface.core.root.RootShell =
        app.callerface.core.root.SuRootShell()

    @Provides
    @Singleton
    fun provideRootMediaSource(
        @ApplicationContext context: Context,
        shell: app.callerface.core.root.RootShell,
        photoStore: app.callerface.data.photo.PhotoStore,
    ): RootMediaSource = RootMediaSource(context, shell, photoStore)

    @Provides
    @Singleton
    fun provideMeAuthenticator(
        http: app.callerface.data.remote.HttpGateway,
    ): app.callerface.data.source.MeAuthenticator =
        app.callerface.data.source.MeAuthenticator(http, BuildConfig.ME_BASE_URL)

    /**
     * Eyecon, speaking the app's own protocol.
     *
     * The client id identifies the account holder, so it comes from the
     * signed-in Eyecon app and is supplied by the user.
     */
    @Provides
    @Singleton
    fun provideEyeconSource(
        http: app.callerface.data.remote.HttpGateway,
        settingsStore: SettingsStore,
    ): app.callerface.data.source.EyeconSource =
        app.callerface.data.source.EyeconSource(http) {
            settingsStore.snapshot().eyeconClientId
        }

    /** The Eyecon photo endpoint, which returns the caller's picture. */
    @Provides
    @Singleton
    fun provideEyeconPhotoSource(
        http: app.callerface.data.remote.HttpGateway,
        photoStore: app.callerface.data.photo.PhotoStore,
        settingsStore: SettingsStore,
    ): app.callerface.data.source.EyeconPhotoSource =
        app.callerface.data.source.EyeconPhotoSource(http, photoStore) {
            settingsStore.snapshot().eyeconClientId
        }

    /**
     * Truecaller, speaking the app's own protocol.
     *
     * The bearer value is the account's server issued installation id, which
     * lives for about 72 hours and has to be copied from the signed-in app.
     */
    @Provides
    @Singleton
    fun provideTruecallerSource(
        http: app.callerface.data.remote.HttpGateway,
        settingsStore: SettingsStore,
    ): app.callerface.data.source.TruecallerSource =
        app.callerface.data.source.TruecallerSource(
            http = http,
            tokenProvider = { settingsStore.snapshot().truecallerToken },
            regionProvider = { settingsStore.snapshot().region },
        )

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
        eyecon: app.callerface.data.source.EyeconSource,
        eyeconPhoto: app.callerface.data.source.EyeconPhotoSource,
        truecaller: app.callerface.data.source.TruecallerSource,
        rapidEyecon: RapidEyeconSource,
        rootMedia: RootMediaSource,
    ): List<@JvmSuppressWildcards LookupSource> = listOf(
        // The sources that can name a person come first.
        me,
        truecaller,
        eyecon,
        rapidEyecon,
        tellows,
        // The photo and verdict sources fill in what the name sources missed.
        eyeconPhoto,
        skipCalls,
        rootMedia,
    )

    private const val RAPID_HOST = "caller-id-social-search-eyecon.p.rapidapi.com"
}
