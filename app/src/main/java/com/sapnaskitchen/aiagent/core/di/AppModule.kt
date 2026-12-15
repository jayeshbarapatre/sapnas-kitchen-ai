package com.sapnaskitchen.aiagent.core.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.sapnaskitchen.aiagent.BuildConfig
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.time.SystemClock
import com.sapnaskitchen.aiagent.data.backup.BackupRepositoryImpl
import com.sapnaskitchen.aiagent.data.repository.AuditRepositoryImpl
import com.sapnaskitchen.aiagent.data.repository.ConversationRepositoryImpl
import com.sapnaskitchen.aiagent.data.repository.CustomerRepositoryImpl
import com.sapnaskitchen.aiagent.data.repository.EventRepositoryImpl
import com.sapnaskitchen.aiagent.data.repository.MenuRepositoryImpl
import com.sapnaskitchen.aiagent.data.repository.OrderRepositoryImpl
import com.sapnaskitchen.aiagent.data.settings.IntegrationStatusRepositoryImpl
import com.sapnaskitchen.aiagent.data.settings.SettingsRepositoryImpl
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.BackupRepository
import com.sapnaskitchen.aiagent.domain.repository.ConnectionTester
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.maps.MapsConnectionTester
import com.sapnaskitchen.aiagent.integrations.openai.OpenAiConnectionTester
import com.sapnaskitchen.aiagent.integrations.porter.PorterConnectionTester
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppConnectionTester
import com.sapnaskitchen.aiagent.security.CredentialVault
import com.sapnaskitchen.aiagent.security.KeystoreCipher
import com.sapnaskitchen.aiagent.security.SecretCipher
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

private val Context.settingsStore by preferencesDataStore(SettingsRepositoryImpl.SETTINGS_STORE)
private val Context.statusStore by preferencesDataStore(IntegrationStatusRepositoryImpl.STATUS_STORE)
private val Context.vaultStore by preferencesDataStore(CredentialVault.VAULT_STORE)

@Module
@InstallIn(SingletonComponent::class)
object AppProvidesModule {

    @Provides @Singleton @Named(SettingsRepositoryImpl.SETTINGS_STORE)
    fun settingsStore(@ApplicationContext c: Context): DataStore<Preferences> = c.settingsStore

    @Provides @Singleton @Named(IntegrationStatusRepositoryImpl.STATUS_STORE)
    fun statusStore(@ApplicationContext c: Context): DataStore<Preferences> = c.statusStore

    @Provides @Singleton @Named(CredentialVault.VAULT_STORE)
    fun vaultStore(@ApplicationContext c: Context): DataStore<Preferences> = c.vaultStore

    @Provides @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "SapnasKitchenAiAgent/${BuildConfig.VERSION_NAME}").build())
        }
        .build()

    @Provides @Singleton
    fun endpoints(): IntegrationEndpoints = IntegrationEndpoints()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindsModule {
    @Binds abstract fun clock(impl: SystemClock): Clock
    @Binds abstract fun cipher(impl: KeystoreCipher): SecretCipher
    @Binds abstract fun credentials(impl: CredentialVault): CredentialRepository
    @Binds abstract fun settings(impl: SettingsRepositoryImpl): SettingsRepository
    @Binds abstract fun status(impl: IntegrationStatusRepositoryImpl): IntegrationStatusRepository
    @Binds abstract fun orders(impl: OrderRepositoryImpl): OrderRepository
    @Binds abstract fun menu(impl: MenuRepositoryImpl): MenuRepository
    @Binds abstract fun conversations(impl: ConversationRepositoryImpl): ConversationRepository
    @Binds abstract fun audit(impl: AuditRepositoryImpl): AuditRepository
    @Binds abstract fun customers(impl: CustomerRepositoryImpl): com.sapnaskitchen.aiagent.domain.repository.CustomerRepository
    @Binds abstract fun events(impl: EventRepositoryImpl): com.sapnaskitchen.aiagent.domain.repository.EventRepository
    @Binds abstract fun backup(impl: BackupRepositoryImpl): BackupRepository
    /** Every live AI call goes through the gateway (cost limits, quota handling, no provider auto-switching). */
    @Binds abstract fun liveModel(impl: com.sapnaskitchen.aiagent.ai.AiGateway): com.sapnaskitchen.aiagent.ai.LanguageModel
    @Binds abstract fun aiUsage(impl: com.sapnaskitchen.aiagent.ai.PrefsAiUsageStore): com.sapnaskitchen.aiagent.ai.AiUsageStore
    @Binds abstract fun aiAlerts(impl: com.sapnaskitchen.aiagent.ai.NotificationAiAlerts): com.sapnaskitchen.aiagent.ai.AiAlerts
    @Binds abstract fun notifier(impl: com.sapnaskitchen.aiagent.automation.AndroidOwnerNotifier): com.sapnaskitchen.aiagent.automation.OwnerNotifier

    @Binds abstract fun messaging(impl: com.sapnaskitchen.aiagent.data.repository.MessagingRepositoryImpl): com.sapnaskitchen.aiagent.domain.repository.MessagingRepository
    @Binds abstract fun payments(impl: com.sapnaskitchen.aiagent.data.repository.PaymentRepositoryImpl): com.sapnaskitchen.aiagent.domain.repository.PaymentRepository
    @Binds abstract fun ownerNotifications(impl: com.sapnaskitchen.aiagent.data.repository.OwnerNotificationRepositoryImpl): com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository
    @Binds abstract fun takeovers(impl: com.sapnaskitchen.aiagent.data.repository.TakeoverRepositoryImpl): com.sapnaskitchen.aiagent.domain.repository.TakeoverRepository
    @Binds abstract fun orderWorkflowListener(impl: com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine): com.sapnaskitchen.aiagent.domain.usecase.OrderWorkflowListener
    @Binds abstract fun paymentEventSink(impl: com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine): com.sapnaskitchen.aiagent.domain.usecase.PaymentEventSink
    @Binds abstract fun pushTransport(impl: com.sapnaskitchen.aiagent.integrations.push.FcmPushTransport): com.sapnaskitchen.aiagent.automation.notifications.PushTransport
    @Binds abstract fun localNotificationPoster(impl: com.sapnaskitchen.aiagent.automation.notifications.AndroidLocalNotificationPoster): com.sapnaskitchen.aiagent.automation.notifications.LocalNotificationPoster
    @Binds abstract fun privateFiles(impl: com.sapnaskitchen.aiagent.data.repository.InternalFileStore): com.sapnaskitchen.aiagent.data.repository.PrivateFileStore
    @Binds abstract fun manualSendHandoff(impl: com.sapnaskitchen.aiagent.integrations.whatsapp.NotificationManualSendHandoff): com.sapnaskitchen.aiagent.integrations.whatsapp.ManualSendHandoff
    @Binds abstract fun retryScheduler(impl: com.sapnaskitchen.aiagent.automation.messaging.WorkManagerRetryScheduler): com.sapnaskitchen.aiagent.automation.messaging.RetryScheduler

    @Binds @IntoSet abstract fun openAiTester(impl: OpenAiConnectionTester): ConnectionTester
    @Binds @IntoSet abstract fun geminiTester(impl: com.sapnaskitchen.aiagent.integrations.gemini.GeminiConnectionTester): ConnectionTester
    @Binds @IntoSet abstract fun mapsTester(impl: MapsConnectionTester): ConnectionTester
    @Binds @IntoSet abstract fun whatsAppTester(impl: WhatsAppConnectionTester): ConnectionTester
    @Binds @IntoSet abstract fun porterTester(impl: PorterConnectionTester): ConnectionTester
    @Binds @IntoSet abstract fun backendTester(impl: com.sapnaskitchen.aiagent.integrations.backend.BackendConnectionTester): ConnectionTester
}
