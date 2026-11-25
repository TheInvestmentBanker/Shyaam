package com.example.data.remote

import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.*

interface ShyaamApiService {

    // --- Auth & Account ---
    @POST("auth/register")
    suspend fun register(@Body body: RegisterBody): Response<AuthSessionResponse>

    @POST("auth/login")
    suspend fun login(@Body body: LoginBody): Response<AuthSessionResponse>

    @POST("auth/refresh")
    fun refreshSync(@Body body: RefreshBody): Call<AuthSessionResponse>

    @POST("auth/logout")
    suspend fun logout(@Body body: LogoutBody): Response<SuccessMessageDto>

    @POST("auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordBody): Response<SuccessMessageDto>

    @POST("auth/reset-password")
    suspend fun resetPassword(@Body body: ResetPasswordBody): Response<SuccessMessageDto>

    @GET("auth/me")
    suspend fun getMe(): Response<UserResponse>

    @PATCH("auth/me")
    suspend fun updateMe(@Body body: UpdateProfileBody): Response<UserResponse>

    @POST("auth/change-password")
    suspend fun changePassword(@Body body: ChangePasswordBody): Response<ChangePasswordResponse>

    @DELETE("auth/me")
    suspend fun deleteAccount(): Response<SuccessMessageDto>

    // --- Assistance Requests ---
    @GET("requests")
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

    @POST("requests")
    suspend fun createRequest(
        @Body body: CreateRequestBody,
        @Header("Idempotency-Key") idempotencyKey: String? = null
    ): Response<SingleRequestResponse>

    @GET("requests/{id}")
    suspend fun getRequestById(@Path("id") id: String): Response<SingleRequestResponse>

    @PATCH("requests/{id}")
    suspend fun updateRequest(
        @Path("id") id: String,
        @Body body: UpdateRequestBody
    ): Response<SingleRequestResponse>

    @POST("requests/{id}/close")
    suspend fun closeRequest(
        @Path("id") id: String,
        @Body body: CloseRequestBody
    ): Response<SingleRequestResponse>

    @Multipart
    @POST("requests/{id}/images")
    suspend fun uploadRequestImages(
        @Path("id") id: String,
        @Part images: List<MultipartBody.Part>
    ): Response<DocumentUploadResponse>

    @GET("requests/{id}/images")
    suspend fun getRequestImages(@Path("id") id: String): Response<ImagesListResponse>

    @GET("requests/{id}/images/{imageId}")
    suspend fun downloadRequestImage(
        @Path("id") id: String,
        @Path("imageId") imageId: String
    ): Response<ResponseBody>

    @Multipart
    @POST("requests/{id}/document")
    suspend fun uploadRequestDocument(
        @Path("id") id: String,
        @Part document: MultipartBody.Part
    ): Response<DocumentUploadResponse>

    @GET("requests/{id}/document")
    suspend fun downloadRequestDocument(@Path("id") id: String): Response<ResponseBody>

    @GET("requests/{id}/boost-eligibility")
    suspend fun getBoostEligibility(@Path("id") id: String): Response<BoostEligibilityDto>

    // --- Contact Requests & Consent ---
    @POST("contacts")
    suspend fun createContactRequest(@Body body: CreateContactBody): Response<ContactRequestResponse>

    @GET("contacts/sent")
    suspend fun getSentContactRequests(): Response<ContactRequestsListResponse>

    @GET("contacts/received")
    suspend fun getReceivedContactRequests(): Response<ContactRequestsListResponse>

    @POST("contacts/{id}/accept")
    suspend fun acceptContactRequest(
        @Path("id") id: String,
        @Body body: AcceptContactBody
    ): Response<ContactRequestResponse>

    @POST("contacts/{id}/reject")
    suspend fun rejectContactRequest(@Path("id") id: String): Response<ContactRequestResponse>

    @POST("contacts/{id}/cancel")
    suspend fun cancelContactRequest(@Path("id") id: String): Response<SuccessMessageDto>

    @POST("contacts/{id}/revoke-consent")
    suspend fun revokeConsent(@Path("id") id: String): Response<ContactRequestResponse>

    @GET("contacts/{id}/consent")
    suspend fun getConsentForContact(@Path("id") id: String): Response<ContactRequestResponse>

    // --- Assistance Records & Mutual Confirmation ---
    @GET("assistance")
    suspend fun getAssistanceRecords(): Response<AssistanceRecordsListResponse>

    @POST("assistance/report")
    suspend fun reportAssistance(@Body body: ReportAssistanceBody): Response<AssistanceRecordResponse>

    @POST("assistance/{id}/respond")
    suspend fun respondToAssistance(
        @Path("id") id: String,
        @Body body: RespondAssistanceBody
    ): Response<AssistanceRecordResponse>

    // --- Leaderboard, Hall of Fame, Achievements ---
    @GET("leaderboard")
    suspend fun getLeaderboard(
        @Query("scope") scope: String = "NATIONAL",
        @Query("category") category: String = "COMMUNITY_CHAMPIONS",
        @Query("period") period: String = "ALL_TIME",
        @Query("state") state: String? = null,
        @Query("city") city: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 30
    ): Response<LeaderboardResponse>

    @GET("leaderboard/hall-of-fame")
    suspend fun getHallOfFame(
        @Query("state") state: String? = null,
        @Query("city") city: String? = null
    ): Response<HallOfFameResponse>

    @GET("leaderboard/achievements/me")
    suspend fun getMyAchievements(): Response<MyAchievementsResponse>

    // --- Notifications ---
    @GET("notifications")
    suspend fun getNotifications(): Response<NotificationsListResponse>

    @GET("notifications/unread-count")
    suspend fun getUnreadCount(): Response<UnreadCountResponse>

    @POST("notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: String): Response<SuccessMessageDto>

    @POST("notifications/read-all")
    suspend fun markAllNotificationsRead(): Response<SuccessMessageDto>

    @POST("notifications/fcm-token")
    suspend fun registerFcmToken(@Body body: FcmTokenBody): Response<SuccessMessageDto>

    // --- Ads Remote Config ---
    @GET("ads/config")
    suspend fun getAdsConfig(): Response<RemoteAdConfigResponse>

    // --- Safety Reports ---
    @POST("reports")
    suspend fun submitReport(@Body body: CreateReportBody): Response<SuccessMessageDto>

    // --- Admin (Strictly server-enforced is_admin === true) ---
    @GET("admin/overview")
    suspend fun getAdminOverview(): Response<AdminOverviewResponse>

    @GET("admin/users")
    suspend fun getAdminUsers(): Response<UsersListResponse>

    @POST("admin/users/{id}/status")
    suspend fun adminUpdateUserStatus(
        @Path("id") userId: String,
        @Body body: AdminUserStatusBody
    ): Response<SuccessMessageDto>

    @GET("admin/requests")
    suspend fun getAdminRequests(
        @Query("moderationStatus") moderationStatus: String? = null
    ): Response<PaginatedRequestsResponse>

    @POST("admin/requests/{id}/moderate")
    suspend fun adminModerateRequest(
        @Path("id") requestId: String,
        @Body body: AdminModerateRequestBody
    ): Response<SuccessMessageDto>

    @GET("admin/reports")
    suspend fun getAdminReports(): Response<AdminReportsListResponse>

    @POST("admin/reports/{id}/status")
    suspend fun adminUpdateReportStatus(
        @Path("id") reportId: String,
        @Body body: AdminReportStatusBody
    ): Response<SuccessMessageDto>

    @GET("admin/audit-logs")
    suspend fun getAdminAuditLogs(): Response<AdminAuditLogsResponse>

    @PATCH("admin/ads-config")
    suspend fun adminUpdateAdsConfig(@Body body: AdminAdsConfigPatchBody): Response<RemoteAdConfigResponse>
}
