package com.vyra.core.data

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface DataModule {
    @Binds fun auth(repository: DefaultAuthRepository): AuthRepository

    @Binds fun search(repository: DefaultSearchRepository): SearchRepository

    @Binds fun account(repository: DefaultAccountRepository): AccountRepository

    @Binds fun posts(repository: DefaultPostRepository): PostRepository

    @Binds fun comments(repository: DefaultCommentRepository): CommentRepository

    @Binds fun people(repository: DefaultPeopleRepository): PeopleRepository

    @Binds fun safety(repository: DefaultSafetyRepository): SafetyRepository

    @Binds fun stories(repository: DefaultStoryRepository): StoryRepository

    @Binds fun chats(repository: DefaultChatRepository): ChatRepository

    @Binds fun notifications(repository: DefaultNotificationRepository): NotificationRepository

    @Binds fun push(repository: DefaultPushRepository): PushRepository

    @Binds fun auri(repository: DefaultAuriRepository): AuriRepository

    @Binds fun auriTools(tools: DefaultAuriTools): AuriTools

    @Binds fun missions(repository: DefaultMissionRepository): MissionRepository

    @Binds fun communities(repository: DefaultCommunityRepository): CommunityRepository

    @Binds fun opportunities(repository: DefaultOpportunityRepository): OpportunityRepository

    @Binds fun settings(repository: DefaultSettingsRepository): SettingsRepository

    @Binds fun twoFactor(repository: DefaultTwoFactorRepository): TwoFactorRepository

    @Binds fun preferences(repository: DefaultPreferencesRepository): PreferencesRepository

    @Binds fun screenTime(repository: DefaultScreenTimeRepository): ScreenTimeRepository

    @Binds fun email(repository: DefaultEmailRepository): EmailRepository

    @Binds fun outbox(outbox: DefaultOutbox): Outbox

    @Binds fun moderation(repository: DefaultModerationRepository): ModerationRepository

    @Binds fun tags(repository: DefaultTagRepository): TagRepository

    @Binds fun lives(repository: DefaultLiveRepository): LiveRepository

    @Binds fun onboarding(repository: DefaultOnboardingRepository): OnboardingRepository

    @Binds fun postTools(repository: DefaultPostToolsRepository): PostToolsRepository

    @Binds fun sounds(repository: DefaultSoundRepository): SoundRepository

    @Binds fun calls(repository: DefaultCallRepository): CallRepository

    @Binds fun downloads(downloader: SystemFileDownloader): FileDownloader

    @Binds fun photos(encoder: CoilPhotoEncoder): PhotoEncoder

    @Binds fun videos(reader: ContentVideoReader): VideoReader

    @Binds fun documents(reader: ContentDocumentReader): DocumentReader
}
