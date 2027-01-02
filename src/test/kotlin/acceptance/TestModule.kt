package acceptance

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
import com.kos.common.JWTConfig
import com.kos.credentials.CredentialsController
import com.kos.credentials.CredentialsService
import com.kos.passwords.PasswordsService
import com.kos.passwords.PasswordsController
import com.kos.credentials.repository.CredentialsDatabaseRepository
import com.kos.passwords.repository.PasswordResetsDatabaseRepository
import com.kos.datacache.DataCacheService
import com.kos.datacache.repository.DataCacheDatabaseRepository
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
import com.kos.eventsourcing.events.NewEventsSignal
import com.kos.eventsourcing.subscriptions.EventSubscription
import com.kos.leases.Lease
import java.time.Duration
import com.kos.leases.LeasesDatabaseRepository
import com.kos.eventsourcing.events.SkippedEventsController
import com.kos.eventsourcing.subscriptions.EventSubscriptionController
import com.kos.eventsourcing.subscriptions.EventSubscriptionService
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsDatabaseRepository
import com.kos.eventsourcing.subscriptions.sync.EntitiesEventProcessor
import com.kos.eventsourcing.subscriptions.sync.GameSyncEventProcessor
import com.kos.eventsourcing.subscriptions.sync.PasswordResetsEventProcessor
import com.kos.eventsourcing.subscriptions.sync.RegistrationsEventProcessor
import com.kos.emails.InMemoryEmailSender
import com.kos.eventsourcing.subscriptions.sync.ViewsEventProcessor
import com.kos.plugins.*
import com.kos.registrations.RegistrationsController
import com.kos.registrations.RegistrationsService
import com.kos.registrations.repository.RegistrationsDatabaseRepository
import com.kos.roles.RolesController
import com.kos.roles.RolesService
import com.kos.roles.repository.RolesActivitiesDatabaseRepository
import com.kos.roles.repository.RolesDatabaseRepository
import com.kos.roles.repository.UserRolesDatabaseRepository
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
import com.kos.sources.wowclassic.WowClassicEntityResolver
import com.kos.sources.wowforever.WowForeverEntityResolver
import com.kos.sources.wowforever.WowForeverEntitySearcher
import com.kos.sources.wowforever.WowForeverEntitySynchronizer
import com.kos.sources.wowforever.WowForeverGuildResolver
import com.kos.sources.wowforever.itemlevels.WowForeverItemLevelDatabaseRepository
import com.kos.sources.wowforever.media.WowForeverMediaDatabaseRepository
import com.kos.sources.wowclassic.WowClassicEntitySynchronizer
import com.kos.sources.wowclassic.WowClassicGuildResolver
import com.kos.sources.wowclassic.WowClassicGuildUpdater
import com.kos.sources.wowclassic.staticdata.wowitems.WowItemsDatabaseRepository
import com.kos.tasks.TaskType
import com.kos.tasks.TasksController
import com.kos.tasks.TasksService
import com.kos.tasks.repository.TasksDatabaseRepository
import com.kos.tasks.runners.*
import com.kos.views.Game
import com.kos.views.ViewsController
import com.kos.views.ViewsEventService
import com.kos.views.ViewsService
import com.kos.views.repository.ViewsDatabaseRepository
import io.ktor.client.*
import io.ktor.server.application.*
import org.jetbrains.exposed.v1.jdbc.Database

data class TestSubscriptions(
    val views: EventSubscription,
    val syncLol: EventSubscription,
    val syncWow: EventSubscription,
    val syncWowClassic: EventSubscription,
    val syncWowForever: EventSubscription,
    val entities: EventSubscription,
    val registrations: EventSubscription,
    val passwordResets: EventSubscription,
    val emailSender: InMemoryEmailSender,
)

fun Application.testModule(db: Database, jwtConfig: JWTConfig): TestSubscriptions {

    val retryConfig = RetryConfig(maxRetries = 1, delayTime = 0)
    val raiderIoHttpClient = RaiderIoHttpClient(HttpClient(mockHttpClient.engine) {
        raiderIoHttpClientConfig(
            retryConfig,
            apiKey = "test-key"
        )
    })
    val riotHttpClient =
        RiotHttpClient(HttpClient(mockHttpClient.engine) { riotHttpClientConfig(retryConfig, "test-api-key") })
    val blizzardAuthClient = BlizzardHttpAuthClient(mockHttpClient, BlizzardCredentials("id", "secret"))
    val blizzardClient = BlizzardHttpClient(HttpClient(mockHttpClient.engine) {
        blizzardHttpClientConfig(
            retryConfig,
            blizzardAuthClient
        )
    })

    val eventStore = EventStoreDatabase(db)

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
    val wowItemsDatabaseRepository = WowItemsDatabaseRepository(db)
    val dataCacheRepository = DataCacheDatabaseRepository(db)
    val seasonRepository = WowSeasonDatabaseRepository(db)
    val staticDataRepository = WowExpansionDatabaseRepository(db)
    val viewsRepository = ViewsDatabaseRepository(db)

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
    val lolEntitySynchronizer = LolEntitySynchronizer(dataCacheRepository, riotHttpClient)
    val wowClassicEntitySynchronizer = WowClassicEntitySynchronizer(
        dataCacheRepository,
        blizzardClient,
        wowItemsDatabaseRepository
    )
    val wowEntitySynchronizer =
        WowEntitySynchronizer(dataCacheRepository, raiderIoHttpClient, blizzardClient, seasonRepository)
    val wowForeverMediaRepository = WowForeverMediaDatabaseRepository(db)
    val wowForeverEntitySynchronizer =
        WowForeverEntitySynchronizer(
            dataCacheRepository,
            blizzardClient,
            WowheadHttpClient(HttpClient(mockHttpClient.engine) { wowheadHttpClientConfig(retryConfig) }),
            wowForeverMediaRepository,
            WowForeverItemLevelDatabaseRepository(db)
        )
    val entitySynchronizerProvider =
        EntitySynchronizerProvider(
            wowSynchronizer = wowEntitySynchronizer,
            wowClassicSynchronizer = wowClassicEntitySynchronizer,
            lolSynchronizer = lolEntitySynchronizer,
            wowForeverSynchronizer = wowForeverEntitySynchronizer
        )

    val wowSeasonService = WowSeasonService(staticDataRepository, seasonRepository, raiderIoHttpClient)
    val dataCacheService = DataCacheService(dataCacheRepository)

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
        5
    )
    val entitiesController = EntitiesController(dataCacheService, entitiesService, groupsService, entitySyncService)

    val viewsService = ViewsService(viewsRepository, entitiesService, groupsService, dataCacheService, rolesService, eventStore)
    val viewsController = ViewsController(viewsService, groupsService)
    val passwordResetsRepository = PasswordResetsDatabaseRepository(db)
    val credentialsService =
        CredentialsService(credentialsRepository, passwordResetsRepository, rolesService, authService, viewsService)
    val viewsEventService = ViewsEventService(viewsRepository, entitiesService, groupsService, credentialsService)
    val emailSender = InMemoryEmailSender()
    val passwordsService = PasswordsService(
        passwordResetsRepository,
        credentialsService,
        eventStore,
        emailSender,
        "https://alcaland.test/reset"
    )
    val credentialsController = CredentialsController(credentialsService, authService)
    val passwordsController = PasswordsController(passwordsService)

    val sourcesService = SourcesService(wowSeasonService)
    val sourcesController = SourcesController(sourcesService)

    val stalenessRule = StalenessSyncRule(
        entitiesRepository,
        30,
        SyncBudget(
            mapOf(
                Game.LOL to Int.MAX_VALUE,
                Game.WOW to Int.MAX_VALUE,
                Game.WOW_CLASSIC to Int.MAX_VALUE,
                Game.WOW_FOREVER to Int.MAX_VALUE
            )
        )
    )
    val syncEntitySelector = SyncEntitySelector(stalenessRule)

    val tasksRepository = TasksDatabaseRepository(db)
    val taskRunnerProvider = TaskRunnerProvider(
        listOf(
            TokenCleanupTaskRunner(authService),
            TaskCleanupTaskRunner(tasksRepository),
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
                300L
            )
        )
    )
    val tasksService = TasksService(tasksRepository, taskRunnerProvider)
    val tasksController = TasksController(tasksService)

    val subscriptionsRepository = SubscriptionsDatabaseRepository(db)
    fun testLease(subscription: String) =
        Lease(leasesRepository, "subscription:$subscription", "test-instance", Duration.ofMinutes(5))
    val eventSubscriptionsService = EventSubscriptionService(subscriptionsRepository, eventStore, NewEventsSignal())
    val eventSubscriptionController = EventSubscriptionController(eventSubscriptionsService)
    val skippedEventsController = SkippedEventsController(eventStore)

    val registrationsService = RegistrationsService(
        RegistrationsDatabaseRepository(db),
        credentialsService,
        eventStore,
        emailSender,
        "https://alcaland.test/registro"
    )
    val registrationsController = RegistrationsController(registrationsService)

    val operationsService = com.kos.operations.OperationsService(eventStore)
    val operationsController = com.kos.operations.OperationsController(operationsService)

    configureAuthentication(credentialsService, rolesService, authService, jwtConfig)
    configureSerialization()
    configureCors()
    configureBodyLimit()
    configureRateLimit(
        requestsPerMinute = 300,
        loginsPerMinute = 10,
        externalLookupsPerMinute = 30,
        syncTriggersPerMinute = 20,
        viewDataPerMinute = 120,
        registrationsPerMinute = 5,
        passwordResetsPerMinute = 5,
        entitySearchesPerMinute = 120
    )
    configureStatusPages()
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

    return TestSubscriptions(
        views = EventSubscription("views", eventStore, subscriptionsRepository, testLease("views")) {
            ViewsEventProcessor(it, viewsEventService).process()
        },
        syncLol = EventSubscription("sync-lol", eventStore, subscriptionsRepository, testLease("sync-lol")) {
            GameSyncEventProcessor(it, entitiesService, lolEntitySynchronizer).process()
        },
        syncWow = EventSubscription("sync-wow", eventStore, subscriptionsRepository, testLease("sync-wow")) {
            GameSyncEventProcessor(it, entitiesService, wowEntitySynchronizer).process()
        },
        syncWowClassic = EventSubscription("sync-wow-classic", eventStore, subscriptionsRepository, testLease("sync-wow-classic")) {
            GameSyncEventProcessor(it, entitiesService, wowClassicEntitySynchronizer).process()
        },
        syncWowForever = EventSubscription("sync-wow-forever", eventStore, subscriptionsRepository, testLease("sync-wow-forever")) {
            GameSyncEventProcessor(it, entitiesService, wowForeverEntitySynchronizer).process()
        },
        entities = EventSubscription("entities", eventStore, subscriptionsRepository, testLease("entities")) {
            EntitiesEventProcessor(it, entitiesService).process()
        },
        registrations = EventSubscription("registrations", eventStore, subscriptionsRepository, testLease("registrations")) {
            RegistrationsEventProcessor(it, registrationsService).process()
        },
        passwordResets = EventSubscription("password-resets", eventStore, subscriptionsRepository, testLease("password-resets")) {
            PasswordResetsEventProcessor(it, passwordsService).process()
        },
        emailSender = emailSender,
    )
}
