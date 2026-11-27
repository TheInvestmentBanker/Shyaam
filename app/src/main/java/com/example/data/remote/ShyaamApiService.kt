package com.example.data.remote

import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.*

interface ShyaamApiService {

    // --- Health ---
    @GET("health")
    suspend fun getHealth(): Response<HealthResponse>

    @GET("v1/health")
    suspend fun getV1Health(): Response<HealthResponse>

    // --- Auth & Account ---
    @POST("v1/auth/register")
    suspend fun register(@Body body: RegisterBody): Response<AuthSessionResponse>

    @POST("v1/auth/login")
    suspend fun login(@Body body: LoginBody): Response<AuthSessionResponse>

    @POST("v1/auth/refresh")
    fun refreshSync(@Body body: RefreshBody): Call<AuthSessionResponse>

    @POST("v1/auth/logout")
    suspend fun logout(@Body body: LogoutBody): Response<SuccessMessageDto>

    @POST("v1/auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordBody): Response<SuccessMessageDto>

    @POST("v1/auth/reset-password")
    suspend fun resetPassword(@Body body: ResetPasswordBody): Response<SuccessMessageDto>

    @GET("v1/auth/me")
    suspend fun getMe(): Response<UserResponse>

    @PATCH("v1/auth/me")
    suspend fun updateMe(@Body body: UpdateProfileBody): Response<UserResponse>

    @POST("v1/auth/change-password")
    suspend fun changePassword(@Body body: ChangePasswordBody): Response<ChangePasswordResponse>

    @DELETE("v1/auth/me")
    suspend fun deleteAccount(): Response<SuccessMessageDto>

    // --- Assistance Requests ---
    @GET("v1/requests")
    suspend fun getRequests(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 25,
        @Query("category") category: String? = null,
        @Query("state") state: String? = null,
        @Query("city") city: String? = null,
        @Query("urgencyTier") urgencyTier: String? = null,
        @Query("q") searchQuery: String? = null,
        @Query("mine") mine: Boolean? = null
    ): Response<PaginatedRequestsResponse>

    @POST("v1/requests")
    suspend fun createRequest(
        @Body body: CreateRequestBody,
        @Header("Idempotency-Key") idempotencyKey: String? = null
    ): Response<SingleRequestResponse>

    @GET("v1/requests/{id}")
    suspend fun getRequestById(@Path("id") id: String): Response<SingleRequestResponse>

    @PATCH("v1/requests/{id}")
    suspend fun updateRequest(
        @Path("id") id: String,
        @Body body: UpdateRequestBody
    ): Response<SingleRequestResponse>

    @POST("v1/requests/{id}/close")
    suspend fun closeRequest(
        @Path("id") id: String,
        @Body body: CloseRequestBody
    ): Response<SingleRequestResponse>

    @Multipart
    @POST("v1/requests/{id}/images")
    suspend fun uploadRequestImages(
        @Path("id") id: String,
        @Part images: List<MultipartBody.Part>
    ): Response<DocumentUploadResponse>

    @GET("v1/requests/{id}/images")
    suspend fun getRequestImages(@Path("id") id: String): Response<ImagesListResponse>

    @GET("v1/requests/{id}/images/{imageId}")
    suspend fun downloadRequestImage(
        @Path("id") id: String,
        @Path("imageId") imageId: String,
        @Query("variant") variant: String? = null
    ): Response<ResponseBody>

    @DELETE("v1/requests/{id}/images/{imageId}")
    suspend fun deleteRequestImage(
        @Path("id") id: String,
        @Path("imageId") imageId: String
    ): Response<SuccessMessageDto>

    @GET("v1/requests/{id}/bill-visibility")
    suspend fun getBillVisibility(@Path("id") id: String): Response<BillVisibilityResponse>

    @PATCH("v1/requests/{id}/bill-visibility")
    suspend fun updateBillVisibility(
        @Path("id") id: String,
        @Body body: UpdateBillVisibilityBody
    ): Response<BillVisibilityResponse>

    @Multipart
    @POST("v1/requests/{id}/document")
    suspend fun uploadRequestDocument(
        @Path("id") id: String,
        @Part document: MultipartBody.Part
    ): Response<DocumentUploadResponse>

    @GET("v1/requests/{id}/document")
    suspend fun downloadRequestDocument(@Path("id") id: String): Response<ResponseBody>

    @GET("v1/requests/{id}/boost-eligibility")
    suspend fun getBoostEligibility(@Path("id") id: String): Response<BoostEligibilityDto>

    @GET("v1/requests/{id}/contact-preferences")
    suspend fun getOwnRequestContactPreferences(@Path("id") id: String): Response<PrivateContactPreferencesResponse>

    @GET("v1/requests/{id}/moderation-history")
    suspend fun getRequestModerationHistory(@Path("id") id: String): Response<ModerationHistoryResponse>

    // --- Contact Requests & Consent ---
    @POST("v1/contacts")
    suspend fun createContactRequest(@Body body: CreateContactBody): Response<ContactRequestResponse>

    @GET("v1/contacts/sent")
    suspend fun getSentContactRequests(): Response<ContactRequestsListResponse>

    @GET("v1/contacts/received")
    suspend fun getReceivedContactRequests(): Response<ContactRequestsListResponse>

    @POST("v1/contacts/{id}/accept")
    suspend fun acceptContactRequest(
        @Path("id") id: String,
        @Body body: AcceptContactBody = AcceptContactBody()
    ): Response<ContactRequestResponse>

    @POST("v1/contacts/{id}/consent")
    suspend fun grantContactConsent(
        @Path("id") id: String,
        @Body body: GrantConsentBody
    ): Response<ContactRequestResponse>

    @POST("v1/contacts/{id}/reject")
    suspend fun rejectContactRequest(@Path("id") id: String): Response<ContactRequestResponse>

    @POST("v1/contacts/{id}/cancel")
    suspend fun cancelContactRequest(@Path("id") id: String): Response<SuccessMessageDto>

    @POST("v1/contacts/{id}/revoke-consent")
    suspend fun revokeConsent(@Path("id") id: String): Response<ContactRequestResponse>

    @GET("v1/contacts/{id}/consent")
    suspend fun getConsentForContact(@Path("id") id: String): Response<ContactRequestResponse>

    @GET("v1/contacts/{id}/shared-contact")
    suspend fun getAuthorizedSharedContact(@Path("id") id: String): Response<SharedContactAccessResponse>

    // --- Assistance Records & Mutual Confirmation ---
    @GET("v1/assistance")
    suspend fun getAssistanceRecords(): Response<AssistanceRecordsListResponse>

    @POST("v1/assistance/report")
    suspend fun reportAssistance(@Body body: ReportAssistanceBody): Response<AssistanceRecordResponse>

    @POST("v1/assistance/{id}/respond")
    suspend fun respondToAssistance(
        @Path("id") id: String,
        @Body body: RespondAssistanceBody
    ): Response<AssistanceRecordResponse>

    // --- Leaderboard, Hall of Fame, Achievements ---
    @GET("v1/leaderboard")
    suspend fun getLeaderboard(
        @Query("scope") scope: String = "NATIONAL",
        @Query("category") category: String = "COMMUNITY_CHAMPIONS",
        @Query("period") period: String = "ALL_TIME",
        @Query("state") state: String? = null,
        @Query("city") city: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 30
    ): Response<LeaderboardResponse>

    @GET("v1/leaderboard/hall-of-fame")
    suspend fun getHallOfFame(
        @Query("state") state: String? = null,
        @Query("city") city: String? = null
    ): Response<HallOfFameResponse>

    @GET("v1/leaderboard/achievements/me")
    suspend fun getMyAchievements(): Response<MyAchievementsResponse>

    // --- Notifications ---
    @GET("v1/notifications")
    suspend fun getNotifications(): Response<NotificationsListResponse>

    @GET("v1/notifications/unread-count")
    suspend fun getUnreadCount(): Response<UnreadCountResponse>

    @POST("v1/notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: String): Response<SuccessMessageDto>

    @POST("v1/notifications/read-all")
    suspend fun markAllNotificationsRead(): Response<SuccessMessageDto>

    @POST("v1/notifications/fcm-token")
    suspend fun registerFcmToken(@Body body: FcmTokenBody): Response<SuccessMessageDto>

    // --- Ads Remote Config ---
    @GET("v1/ads/config")
    suspend fun getAdsConfig(): Response<RemoteAdConfigResponse>

    // --- Safety Reports ---
    @POST("v1/reports")
    suspend fun submitReport(@Body body: CreateReportBody): Response<CreateReportResponse>

    // --- Admin (Strictly server-enforced is_admin === true) ---
    @GET("v1/admin/overview")
    suspend fun getAdminOverview(): Response<AdminOverviewResponse>

    @GET("v1/admin/users")
    suspend fun getAdminUsers(): Response<UsersListResponse>

    @POST("v1/admin/users/{id}/status")
    suspend fun adminUpdateUserStatus(
        @Path("id") userId: String,
        @Body body: AdminUserStatusBody
    ): Response<SuccessMessageDto>

    @GET("v1/admin/requests")
    suspend fun getAdminRequests(
        @Query("moderationStatus") moderationStatus: String? = null
    ): Response<AdminRequestsListResponse>

    @GET("v1/admin/requests/{id}/moderation-history")
    suspend fun getAdminRequestModerationHistory(
        @Path("id") requestId: String
    ): Response<ModerationHistoryResponse>

    @POST("v1/admin/requests/{id}/moderate")
    suspend fun adminModerateRequest(
        @Path("id") requestId: String,
        @Body body: AdminModerateRequestBody
    ): Response<SuccessMessageDto>

    @GET("v1/admin/reports")
    suspend fun getAdminReports(): Response<AdminReportsListResponse>

    @POST("v1/admin/reports/{id}/status")
    suspend fun adminUpdateReportStatus(
        @Path("id") reportId: String,
        @Body body: AdminReportStatusBody
    ): Response<SuccessMessageDto>

    @GET("v1/admin/audit-logs")
    suspend fun getAdminAuditLogs(): Response<AdminAuditLogsResponse>

    @GET("v1/admin/ads-config")
    suspend fun getAdminAdsConfig(): Response<RemoteAdConfigResponse>

    @PATCH("v1/admin/ads-config")
    suspend fun adminUpdateAdsConfig(@Body body: AdminAdsConfigPatchBody): Response<RemoteAdConfigResponse>
}
