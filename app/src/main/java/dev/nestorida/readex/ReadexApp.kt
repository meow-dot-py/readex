package dev.nestorida.readex

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.nestorida.readex.data.local.db.ReadexDatabase
import dev.nestorida.readex.data.local.prefs.UserPreferencesRepository
import dev.nestorida.readex.data.local.security.KeystoreSessionVault
import dev.nestorida.readex.data.local.storage.DownloadStorage
import dev.nestorida.readex.data.local.storage.SafDownloadStorage
import dev.nestorida.readex.data.remote.ApiRateLimiter
import dev.nestorida.readex.data.remote.AtHomePageLoader
import dev.nestorida.readex.data.remote.MangaDexApi
import dev.nestorida.readex.data.repository.AccountRepository
import dev.nestorida.readex.data.repository.AndroidReleaseNotifier
import dev.nestorida.readex.data.repository.AutomationRepository
import dev.nestorida.readex.data.repository.CatalogRepository
import dev.nestorida.readex.data.repository.DownloadRepository
import dev.nestorida.readex.data.repository.MangaDexChapterDownloadFetcher
import dev.nestorida.readex.data.repository.MangaDexChapterReleaseSource
import dev.nestorida.readex.data.repository.ReaderRepository
import dev.nestorida.readex.worker.NotificationHelper
import dev.nestorida.readex.worker.WorkManagerDownloadScheduler
import dev.nestorida.readex.worker.WorkManagerSyncScheduler
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val httpClient: OkHttpClient = MangaDexApi.defaultOkHttpClient()
    val rateLimiter: ApiRateLimiter = ApiRateLimiter()
    val api: MangaDexApi = MangaDexApi(httpClient = httpClient, rateLimiter = rateLimiter)
    val pageLoader: AtHomePageLoader = AtHomePageLoader(context = appContext, httpClient = httpClient)

    val database: ReadexDatabase = ReadexDatabase.build(appContext)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)
    val sessionVault: KeystoreSessionVault = KeystoreSessionVault(appContext)
    val downloadStorage: DownloadStorage = SafDownloadStorage(appContext)

    val catalogRepository: CatalogRepository = CatalogRepository(
        api = api,
        mangaDao = database.mangaDao(),
    )

    val accountRepository: AccountRepository = AccountRepository(
        vault = sessionVault,
        db = database,
        gateway = api,
        syncScheduler = WorkManagerSyncScheduler(appContext),
    )

    val isNetworkMetered: () -> Boolean = {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        cm?.isActiveNetworkMetered == true
    }

    val downloadRepository: DownloadRepository = DownloadRepository(
        downloadDao = database.downloadDao(),
        readingProgressDao = database.readingProgressDao(),
        libraryDao = database.libraryDao(),
        storage = downloadStorage,
        fetcher = MangaDexChapterDownloadFetcher(api = api, pageLoader = pageLoader),
        preferencesFlow = preferencesRepository.preferences,
        scheduler = WorkManagerDownloadScheduler(appContext),
        isNetworkMetered = isNetworkMetered,
    )

    val automationRepository: AutomationRepository = AutomationRepository(
        downloadDao = database.downloadDao(),
        mangaDao = database.mangaDao(),
        readingProgressDao = database.readingProgressDao(),
        libraryDao = database.libraryDao(),
        downloadRepository = downloadRepository,
        releaseSource = MangaDexChapterReleaseSource(api),
        notifier = AndroidReleaseNotifier(appContext),
        preferencesFlow = preferencesRepository.preferences,
        isNetworkMetered = isNetworkMetered,
    )

    val readerRepository: ReaderRepository = ReaderRepository(
        api = api,
        pageLoader = pageLoader,
        progressDao = database.readingProgressDao(),
        downloadDao = database.downloadDao(),
        downloadStorage = downloadStorage,
        cacheDir = appContext.cacheDir,
    )
}

class ReadexApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannel(this)
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.httpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "coil_covers").toOkioPath())
                    .maxSizeBytes(80L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
