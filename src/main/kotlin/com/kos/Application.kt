package com.kos

import com.kos.entities.groups.repository.WowGuildsDatabaseRepository
import com.kos.entities.groups.GroupSource
import com.kos.entities.groups.GroupUpdater
import com.kos.entities.groups.GroupsService
import com.kos.activities.ActivitiesController
import com.kos.activities.ActivitiesService
import com.kos.activities.repository.ActivitiesDatabaseRepository
import com.kos.auth.AuthController
import com.kos.auth.AuthService
import com.kos.auth.repository.AuthDatabaseRepository
import com.kos.clients.blizzard.BlizzardHttpAuthClient
import com.kos.clients.blizzard.BlizzardHttpClient
import com.kos.clients.config.RetryConfig
import com.kos.clients.config.blizzardHttpClientConfig
import com.kos.clients.config.raiderIoHttpClientConfig
import com.kos.clients.config.riotHttpClientConfig
import com.kos.clients.config.wowheadHttpClientConfig
import com.kos.clients.domain.BlizzardCredentials
import com.kos.clients.raiderio.RaiderIoHttpClient
import com.kos.clients.riot.RiotHttpClient
import com.kos.clients.wowhead.WowheadHttpClient
import com.kos.common.DatabaseFactory
import com.kos.common.JWTConfig
import com.kos.common.launchSubscription
import com.kos.credentials.CredentialsController
import com.kos.credentials.CredentialsService
import com.kos.passwords.PasswordsService
import com.kos.passwords.PasswordsController
import com.kos.credentials.repository.CredentialsDatabaseRepository
import com.kos.passwords.repository.PasswordResetsDatabaseRepository
import com.kos.datacache.DataCacheService
import com.kos.datacache.repository.DataCacheDatabaseRepository
import com.kos.emails.SmtpEmailSender
import com.kos.emails.gmailSession
import com.kos.entities.EntitiesController
import com.kos.entities.EntitiesService
import com.kos.entities.EntitySyncService
import com.kos.entities.EntityResolverProvider
import com.kos.entities.EntitySearcherProvider
import com.kos.entities.repository.EntitiesDatabaseRepository
import com.kos.entities.sync.EntitySynchronizerProvider
import com.kos.entities.sync.SyncBudget
import com.kos.entities.sync.SyncEntitySelector
import com.kos.entities.sync.rules.StalenessSyncRule
import com.kos.eventsourcing.events.repository.EventStoreDatabase
import com.kos.eventsourcing.subscriptions.EventSubscription
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.NewEventsListener
import com.kos.eventsourcing.events.NewEventsSignal
import com.kos.eventsourcing.subscriptions.EventProcessOutcome
import com.kos.leases.Lease
import com.kos.leases.LeasesDatabaseRepository
import com.kos.roles.repository.UserRolesDatabaseRepository
import com.kos.tasks.ScheduledTasks
import java.util.UUID
import com.kos.eventsourcing.events.SkippedEventsController
import com.kos.eventsourcing.subscriptions.EventSubscriptionController
import com.kos.eventsourcing.subscriptions.EventSubscriptionService
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsDatabaseRepository
import com.kos.eventsourcing.subscriptions.sync.EntitiesEventProcessor
import com.kos.eventsourcing.subscriptions.sync.GameSyncEventProcessor
import com.kos.eventsourcing.subscriptions.sync.PasswordResetsEventProcessor
import com.kos.eventsourcing.subscriptions.sync.RegistrationsEventProcessor
import com.kos.eventsourcing.subscriptions.sync.ViewsEventProcessor
import com.kos.operations.OperationsController
import com.kos.operations.OperationsService
import com.kos.plugins.*
import com.kos.registrations.RegistrationsController
import com.kos.registrations.RegistrationsService
import com.kos.registrations.repository.RegistrationsDatabaseRepository
import com.kos.roles.RolesController
import com.kos.roles.RolesService
import com.kos.roles.repository.RolesActivitiesDatabaseRepository
import com.kos.roles.repository.RolesDatabaseRepository
import com.kos.sources.SourcesController
import com.kos.sources.SourcesService
import com.kos.sources.lol.LolEntityResolver
import com.kos.sources.lol.LolEntitySynchronizer
import com.kos.sources.lol.LolEntityUpdater
import com.kos.sources.wow.WowEntityResolver
import com.kos.sources.wow.WowEntitySearcher
import com.kos.sources.wow.WowEntitySynchronizer
import com.kos.sources.wow.WowGuildResolver
import com.kos.sources.wow.staticdata.wowexpansion.repository.WowExpansionDatabaseRepository
import com.kos.sources.wow.staticdata.wowseason.WowSeasonService
import com.kos.sources.wow.staticdata.wowseason.repository.WowSeasonDatabaseRepository
import com.kos.sources.wowforever.WowForeverEntityResolver
import com.kos.sources.wowforever.WowForeverEntitySearcher
import com.kos.sources.wowforever.WowForeverGuildResolver
import com.kos.sources.wowforever.WowForeverEntitySynchronizer
import com.kos.sources.wowforever.itemlevels.WowForeverItemLevelDatabaseRepository
import com.kos.sources.wowforever.media.WowForeverMediaDatabaseRepository
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.sources.wowclassic.WowClassicEntitySynchronizer
import com.kos.sources.wowclassic.WowClassicGuildResolver
import com.kos.sources.wowclassic.WowClassicGuildUpdater
import com.kos.sources.wowclassic.staticdata.wowitems.WowItemsDatabaseRepository
import com.kos.tasks.TaskType
import com.kos.tasks.TasksController
import com.kos.tasks.TasksLauncher
import com.kos.tasks.TasksService
import com.kos.tasks.repository.TasksDatabaseRepository
import com.kos.tasks.runners.*
import com.kos.views.Game
import com.kos.views.ViewsController
import com.kos.views.ViewsEventService
import com.kos.views.ViewsService
import com.kos.views.repository.ViewsDatabaseRepository
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService

fun main() {
    embeddedServer(Netty, port = System.getenv("PORT")?.toInt() ?: 8080, host = "0.0.0.0", module = Application::module)
        .start(wait = true)
}

fun Application.module() {
    val riotApiKey = System.getenv("RIOT_API_KEY")
    val raiderIoApiKey = System.getenv("RAIDERIO_API_KEY")
    val requestsPerMinute = System.getenv("REQUESTS_PER_MINUTE")?.toInt() ?: 300
    val loginsPerMinute = System.getenv("LOGINS_PER_MINUTE")?.toInt() ?: 10
    val externalLookupsPerMinute = System.getenv("EXTERNAL_LOOKUPS_PER_MINUTE")?.toInt() ?: 30
    val syncTriggersPerMinute = System.getenv("SYNC_TRIGGERS_PER_MINUTE")?.toInt() ?: 20
    val viewDataPerMinute = System.getenv("VIEW_DATA_PER_MINUTE")?.toInt() ?: 120
    val registrationsPerMinute = System.getenv("REGISTRATIONS_PER_MINUTE")?.toInt() ?: 5
    val passwordResetsPerMinute = System.getenv("PASSWORD_RESETS_PER_MINUTE")?.toInt() ?: 5
    val entitySearchesPerMinute = System.getenv("ENTITY_SEARCHES_PER_MINUTE")?.toInt() ?: 120

    val gmailUser = System.getenv("GMAIL_USER").orEmpty()
    val gmailAppPassword = System.getenv("GMAIL_APP_PASSWORD").orEmpty()

    val jwtConfig = JWTConfig(
        System.getenv("JWT_ISSUER"),
        System.getenv("JWT_SECRET")
    )

    val blizzardCredentials = BlizzardCredentials(
        System.getenv("BLIZZARD_CLIENT_ID"),
        System.getenv("BLIZZARD_CLIENT_SECRET")
    )

    val coroutineScope = CoroutineScope(Dispatchers.IO)

    val db = DatabaseFactory.pooledDatabase()

    val defaultRetryConfig = RetryConfig(3, 1200)
    val raiderIoHttpClient =
        RaiderIoHttpClient(HttpClient(CIO) { raiderIoHttpClientConfig(defaultRetryConfig, raiderIoApiKey) })
    val riotHttpClient = RiotHttpClient(HttpClient(CIO) { riotHttpClientConfig(defaultRetryConfig, riotApiKey) })
    val blizzardAuthClient = BlizzardHttpAuthClient(HttpClient(CIO), blizzardCredentials)
    val blizzardClient =
        BlizzardHttpClient(HttpClient(CIO) { blizzardHttpClientConfig(defaultRetryConfig, blizzardAuthClient) })
    val wowheadClient = WowheadHttpClient(HttpClient(CIO) { wowheadHttpClientConfig(defaultRetryConfig) })

    val newEvents = NewEventsSignal()
    val eventStore = EventStoreDatabase(db, newEvents)
    launch { NewEventsListener(DatabaseFactory::unpooledConnection, newEvents).listen() }

    val credentialsRepository = CredentialsDatabaseRepository(db)

    val activitiesRepository = ActivitiesDatabaseRepository(db)
    val activitiesService = ActivitiesService(activitiesRepository)
    val activitiesController = ActivitiesController(activitiesService)

    val rolesRepository = RolesDatabaseRepository(db)
    val rolesActivitiesRepository = RolesActivitiesDatabaseRepository(db)
    val userRolesRepository = UserRolesDatabaseRepository(db)
    val rolesService = RolesService(rolesRepository, rolesActivitiesRepository, userRolesRepository)
    val rolesController = RolesController(rolesService)

    val authRepository = AuthDatabaseRepository(db)
    val authService = AuthService(authRepository, rolesService, jwtConfig)
    val authController = AuthController(authService)

    val entitiesRepository = EntitiesDatabaseRepository(db)
    val wowGuildsDatabaseRepository = WowGuildsDatabaseRepository(db)
    val seasonRepository = WowSeasonDatabaseRepository(db)

    val wowResolver = WowEntityResolver(entitiesRepository, blizzardClient)
    val wowGuildResolver = WowGuildResolver(entitiesRepository, blizzardClient, seasonRepository)
    val wowClassicResolver = WowClassicEntityResolver(entitiesRepository, blizzardClient)
    val wowClassicGuildResolver = WowClassicGuildResolver(entitiesRepository, blizzardClient, wowClassicResolver)
    val lolResolver = LolEntityResolver(entitiesRepository, riotHttpClient)
    val wowForeverResolver = WowForeverEntityResolver(entitiesRepository, blizzardClient)
    val wowForeverGuildResolver = WowForeverGuildResolver(entitiesRepository, blizzardClient)
    val entityResolverProvider = EntityResolverProvider(
        wowResolver = wowResolver,
        wowClassicResolver = wowClassicResolver,
        lolResolver = lolResolver,
        wowForeverResolver = wowForeverResolver
    )

    val lolUpdater = LolEntityUpdater(riotHttpClient, entitiesRepository)

    val viewsRepository = ViewsDatabaseRepository(db)
    val dataCacheRepository = DataCacheDatabaseRepository(db)

    val staticDataRepository = WowExpansionDatabaseRepository(db)
    val wowSeasonService = WowSeasonService(staticDataRepository, seasonRepository, raiderIoHttpClient)

    val lolEntitySynchronizer = LolEntitySynchronizer(dataCacheRepository, riotHttpClient)

    val wowClassicEntitySynchronizer = WowClassicEntitySynchronizer(
        dataCacheRepository,
        blizzardClient,
        WowItemsDatabaseRepository(db),
        System.getenv("WOW_CLASSIC_SYNC_CONCURRENCY")?.toInt() ?: 10,
    )
    val wowEntitySynchronizer = WowEntitySynchronizer(
        dataCacheRepository,
        raiderIoHttpClient,
        blizzardClient,
        seasonRepository,
        System.getenv("WOW_SYNC_CONCURRENCY")?.toInt() ?: 10,
    )

    val wowForeverMediaRepository = WowForeverMediaDatabaseRepository(db)
    val wowForeverEntitySynchronizer = WowForeverEntitySynchronizer(
        dataCacheRepository,
        blizzardClient,
        wowheadClient,
        wowForeverMediaRepository,
        WowForeverItemLevelDatabaseRepository(db),
        System.getenv("WOW_FOREVER_SYNC_CONCURRENCY")?.toInt() ?: 10,
    )

    val entitySynchronizerProvider =
        EntitySynchronizerProvider(
            wowSynchronizer = wowEntitySynchronizer,
            wowClassicSynchronizer = wowClassicEntitySynchronizer,
            lolSynchronizer = lolEntitySynchronizer,
            wowForeverSynchronizer = wowForeverEntitySynchronizer
        )

    val dataCacheService =
        DataCacheService(dataCacheRepository)

    val groupsService = GroupsService(
        wowGuildsDatabaseRepository,
        mapOf(
            Game.WOW to GroupSource(
                wowGuildResolver,
                GroupUpdater(wowGuildResolver, entitiesRepository, viewsRepository)
            ),
            Game.WOW_CLASSIC to GroupSource(
                wowClassicGuildResolver,
                WowClassicGuildUpdater(wowClassicGuildResolver, entitiesRepository, viewsRepository, dataCacheRepository)
            ),
            Game.WOW_FOREVER to GroupSource(
                wowForeverGuildResolver,
                GroupUpdater(wowForeverGuildResolver, entitiesRepository, viewsRepository)
            )
        )
    )

    val entitySearcherProvider = EntitySearcherProvider(
        wowSearcher = WowEntitySearcher(entitiesRepository, dataCacheService),
        wowForeverSearcher = WowForeverEntitySearcher(entitiesRepository, dataCacheService)
    )
    val entitiesService = EntitiesService(
        entitiesRepository,
        entityResolverProvider,
        entitySearcherProvider,
        dataCacheService,
        eventStore
    )
    val leasesRepository = LeasesDatabaseRepository(db)
    val entitySyncService = EntitySyncService(
        entitiesService,
        entitySynchronizerProvider,
        leasesRepository,
        System.getenv("MAX_SIMULTANEOUS_ENTITY_SYNCS")?.toInt() ?: 5
    )
    val entitiesController = EntitiesController(dataCacheService, entitiesService, groupsService, entitySyncService)

    val viewsService =
        ViewsService(
            viewsRepository,
            entitiesService,
            groupsService,
            dataCacheService,
            rolesService,
            eventStore
        )
    val viewsController = ViewsController(viewsService, groupsService)
    val passwordResetsRepository = PasswordResetsDatabaseRepository(db)
    val credentialsService =
        CredentialsService(credentialsRepository, passwordResetsRepository, rolesService, authService, viewsService)
    val viewsEventService = ViewsEventService(viewsRepository, entitiesService, groupsService, credentialsService)
    val emailSender = SmtpEmailSender(gmailSession(gmailUser, gmailAppPassword), gmailUser)
    val passwordsService = PasswordsService(
        passwordResetsRepository,
        credentialsService,
        eventStore,
        emailSender,
        System.getenv("PASSWORD_RESET_URL")
    )
    val credentialsController = CredentialsController(credentialsService, authService)
    val passwordsController = PasswordsController(passwordsService)

    val registrationsRepository = RegistrationsDatabaseRepository(db)
    val registrationsService = RegistrationsService(
        registrationsRepository,
        credentialsService,
        eventStore,
        emailSender,
        System.getenv("REGISTRATION_URL")
    )
    val registrationsController = RegistrationsController(registrationsService)

    val operationsService = OperationsService(eventStore)
    val operationsController = OperationsController(operationsService)

    val sourcesService = SourcesService(wowSeasonService)
    val sourcesController = SourcesController(sourcesService)

    val stalenessRule = StalenessSyncRule(
        entitiesRepository,
        30,
        SyncBudget(
            mapOf(
                Game.LOL to (System.getenv("LOL_SYNC_BUDGET")?.toInt() ?: 65),
                Game.WOW to (System.getenv("WOW_SYNC_BUDGET")?.toInt() ?: 3300),
                Game.WOW_CLASSIC to (System.getenv("WOW_CLASSIC_SYNC_BUDGET")?.toInt() ?: 4860),
                Game.WOW_FOREVER to (System.getenv("WOW_FOREVER_SYNC_BUDGET")?.toInt() ?: 2000)
            )
        )
    )
    val syncEntitySelector = SyncEntitySelector(stalenessRule)

    val executorService: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    val tasksRepository = TasksDatabaseRepository(db)
    val subscriptionsRepository = SubscriptionsDatabaseRepository(db)
    // Stable across restarts, so a restarted machine gets its leases back instead of waiting for them to expire.
    val instanceId = System.getenv("FLY_MACHINE_ID") ?: UUID.randomUUID().toString()

    fun eventSubscription(name: String, process: suspend (EventWithVersion) -> EventProcessOutcome) =
        EventSubscription(
            name,
            eventStore,
            subscriptionsRepository,
            Lease(leasesRepository, "subscription:$name", instanceId, Duration.ofMinutes(5)),
            process = process
        )

    val eventSubscriptions = listOf(
        eventSubscription("views") { ViewsEventProcessor(it, viewsEventService).process() },
        eventSubscription("sync-lol") { GameSyncEventProcessor(it, entitiesService, lolEntitySynchronizer).process() },
        eventSubscription("sync-wow") { GameSyncEventProcessor(it, entitiesService, wowEntitySynchronizer).process() },
        eventSubscription("sync-wow-classic") {
            GameSyncEventProcessor(it, entitiesService, wowClassicEntitySynchronizer).process()
        },
        eventSubscription("sync-wow-forever") {
            GameSyncEventProcessor(it, entitiesService, wowForeverEntitySynchronizer).process()
        },
        eventSubscription("entities") { EntitiesEventProcessor(it, entitiesService).process() },
        eventSubscription("registrations") { RegistrationsEventProcessor(it, registrationsService).process() },
        eventSubscription("password-resets") { PasswordResetsEventProcessor(it, passwordsService).process() }
    )

    val taskRunnerProvider = TaskRunnerProvider(
        listOf(
            TokenCleanupTaskRunner(authService),
            TaskCleanupTaskRunner(tasksRepository),
            EventCleanupTaskRunner(eventStore, subscriptionsRepository, eventSubscriptions.map { it.subscriptionName }.toSet()),
            UpdateLolEntitiesTaskRunner(entitiesService, lolUpdater),
            CacheClearTaskRunner(dataCacheService),
            UpdateWowClassicGuildsTaskRunner(groupsService),
            UpdateWowGuildsTaskRunner(groupsService),
            UpdateWowForeverGuildsTaskRunner(groupsService),
            UpdateMythicPlusSeasonTaskRunner(wowSeasonService),
            CacheGameDataTaskRunner(
                Game.LOL,
                TaskType.CACHE_LOL_DATA_TASK,
                syncEntitySelector,
                entitySynchronizerProvider
            ),
            CacheGameDataTaskRunner(
                Game.WOW,
                TaskType.CACHE_WOW_DATA_TASK,
                syncEntitySelector,
                entitySynchronizerProvider
            ),
            CacheGameDataTaskRunner(
                Game.WOW_CLASSIC,
                TaskType.CACHE_WOW_CLASSIC_DATA_TASK,
                syncEntitySelector,
                entitySynchronizerProvider
            ),
            CacheGameDataTaskRunner(
                Game.WOW_FOREVER,
                TaskType.CACHE_WOW_FOREVER_DATA_TASK,
                syncEntitySelector,
                entitySynchronizerProvider
            ),
            CacheGameViewDataTaskRunner(
                viewsService,
                entitiesService,
                entitySynchronizerProvider,
                leasesRepository,
                System.getenv("VIEW_SYNC_COOLDOWN_SECONDS")?.toLong() ?: 300L
            )
        )
    )
    val tasksService = TasksService(tasksRepository, taskRunnerProvider)
    monitor.subscribe(ApplicationStopped) {
        runBlocking { withTimeoutOrNull(Duration.ofSeconds(2).toMillis()) { tasksService.shutdown() } }
    }
    val tasksController = TasksController(tasksService)

    coroutineScope.launch {
        TasksLauncher(
            ScheduledTasks(tasksService, tasksRepository, leasesRepository),
            tasksRepository,
            executorService,
            authService,
            dataCacheService,
            coroutineScope
        ).launchTasks()
    }

    val eventSubscriptionsService = EventSubscriptionService(subscriptionsRepository, eventStore, newEvents)
    val eventSubscriptionController = EventSubscriptionController(eventSubscriptionsService)
    val skippedEventsController = SkippedEventsController(eventStore)

    eventSubscriptions.forEach { launchSubscription(it, newEvents) }

    configureAuthentication(credentialsService, rolesService, authService, jwtConfig)
    configureCors()
    configureBodyLimit()
    configureRateLimit(
        requestsPerMinute,
        loginsPerMinute,
        externalLookupsPerMinute,
        syncTriggersPerMinute,
        viewDataPerMinute,
        registrationsPerMinute,
        passwordResetsPerMinute,
        entitySearchesPerMinute
    )
    configureRouting(
        activitiesController,
        authController,
        credentialsController,
        rolesController,
        viewsController,
        tasksController,
        eventSubscriptionController,
        skippedEventsController,
        entitiesController,
        sourcesController,
        operationsController,
        registrationsController,
        passwordsController
    )
    configureSerialization()
    configureLogging()
    configureStatusPages()
}
