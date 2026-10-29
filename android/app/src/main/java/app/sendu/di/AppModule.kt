package app.sendu.di

import android.content.Context
import androidx.room.Room
import app.sendu.BuildConfig
import app.sendu.capture.BufferFiles
import app.sendu.capture.ItemProcessor
import app.sendu.capture.MediaStoreSource
import app.sendu.capture.MemoryController
import app.sendu.crypto.KeyWrapper
import app.sendu.crypto.SenduCrypto
import app.sendu.data.SenduDao
import app.sendu.data.RecipientDao
import app.sendu.data.SenduDatabase
import app.sendu.net.AuthInterceptor
import app.sendu.net.AuthTokens
import app.sendu.net.BlobUploader
import app.sendu.net.DevAuthTokens
import app.sendu.net.FirebaseAuthTokens
import app.sendu.auth.AccountManager
import app.sendu.net.SenduApi
import app.sendu.settings.Settings
import app.sendu.settings.ServerConfig
import app.sendu.people.ContactsSource
import app.sendu.send.SendCoordinator
import app.sendu.capture.ThumbnailLoader
import app.sendu.device.ThermalGuard
import app.sendu.share.ShareManager
import app.sendu.upload.MemorySync
import app.sendu.upload.UploadScheduler
import com.goterl.lazysodium.SodiumAndroid
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun db(@ApplicationContext c: Context): SenduDatabase =
        Room.databaseBuilder(c, SenduDatabase::class.java, "sendu.db").addMigrations(SenduDatabase.MIGRATION_1_2, SenduDatabase.MIGRATION_2_3).build()

    @Provides fun dao(db: SenduDatabase): SenduDao = db.dao()
    @Provides fun recipientDao(db: SenduDatabase): RecipientDao = db.recipients()
    @Provides @Singleton fun crypto(): SenduCrypto = SenduCrypto(SodiumAndroid())
    @Provides @Singleton fun keys(): KeyWrapper = KeyWrapper()
    @Provides @Singleton fun files(@ApplicationContext c: Context) = BufferFiles(c)
    @Provides @Singleton fun source(@ApplicationContext c: Context) = MediaStoreSource(c.contentResolver)

    @Provides @Singleton
    fun processor(@ApplicationContext c: Context, source: MediaStoreSource, dao: SenduDao, crypto: SenduCrypto, files: BufferFiles) =
        ItemProcessor(c.contentResolver, source, dao, crypto, files)

    @Provides @Singleton fun settings(@ApplicationContext c: Context) = Settings(c)
    @Provides @Singleton fun scheduler(@ApplicationContext c: Context) = UploadScheduler(c)
    @Provides @Singleton
    fun authTokens(@ApplicationContext c: Context): AuthTokens =
        if (BuildConfig.FIREBASE_AUTH) FirebaseAuthTokens() else DevAuthTokens(c)

    @Provides @Singleton
    fun account(@ApplicationContext c: Context, api: SenduApi, db: SenduDatabase, files: BufferFiles) =
        AccountManager(c, api, db, files)

    @Provides @Singleton fun server(@ApplicationContext c: Context) = ServerConfig(c)

    @Provides @Singleton
    fun http(tokens: AuthTokens, server: ServerConfig): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(server.interceptor())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    @Provides @Singleton
    fun api(http: OkHttpClient, tokens: AuthTokens): SenduApi = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE.trimEnd('/') + "/")
        .client(http.newBuilder().addInterceptor(AuthInterceptor(tokens)).build()) // token only to our API, never to blob URLs
        .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(SenduApi::class.java)

    @Provides @Singleton fun blobs(http: OkHttpClient, server: ServerConfig) = BlobUploader(http, server)

    @Provides @Singleton
    fun sync(dao: SenduDao, api: SenduApi, blobs: BlobUploader, files: BufferFiles, crypto: SenduCrypto, keys: KeyWrapper) =
        MemorySync(dao, api, blobs, files, crypto, keys)

    @Provides @Singleton
    fun share(@ApplicationContext c: Context, dao: SenduDao, controller: MemoryController, crypto: SenduCrypto, files: BufferFiles) =
        ShareManager(c, dao, controller, crypto, files)

    @Provides @Singleton
    fun controller(
        @ApplicationContext c: Context, dao: SenduDao, crypto: SenduCrypto, keys: KeyWrapper, source: MediaStoreSource,
        processor: ItemProcessor, files: BufferFiles, settings: Settings, scheduler: UploadScheduler, sync: MemorySync,
        recipients: RecipientDao, thermal: ThermalGuard, server: ServerConfig,
    ) = MemoryController(c, dao, crypto, keys, source, processor, files, settings, scheduler, sync, recipients, thermal, server)

    @Provides @Singleton fun thermal(@ApplicationContext c: Context) = ThermalGuard(c)
    @Provides @Singleton fun contacts(@ApplicationContext c: Context) = ContactsSource(c)
    @Provides @Singleton fun thumbs(controller: MemoryController, crypto: SenduCrypto, files: BufferFiles) = ThumbnailLoader(controller, crypto, files)

    @Provides @Singleton
    fun sender(@ApplicationContext c: Context, recipients: RecipientDao, share: ShareManager) = SendCoordinator(c, recipients, share)
}
