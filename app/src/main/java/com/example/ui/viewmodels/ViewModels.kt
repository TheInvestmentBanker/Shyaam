package com.example.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.preferences.ThemeSetting
import com.example.data.local.preferences.UserPreferences
import com.example.data.local.preferences.UserPreferencesRepository
import com.example.data.remote.AdminAdsConfigPatchBody
import com.example.data.remote.DocumentUploadHelper
import com.example.data.remote.PreparedDocument
import com.example.data.remote.TokenStorage
import com.example.data.repository.*
import com.example.domain.model.*
import com.example.domain.repositories.*
import com.example.util.ContactActionHelper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

inline fun <reified VM : ViewModel> simpleViewModelFactory(
    crossinline creator: () -> VM
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(VM::class.java)) {
            return creator() as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val userPrefsRepo: UserPreferencesRepository,
    private val userRepo: UserRepository,
    private val notificationRepo: NotificationRepository,
    private val authRepo: AuthRepository,
    private val tokenStorage: TokenStorage? = null
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = userPrefsRepo.userPreferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserPreferences(
            currentUserId = "",
            currentRole = UserRole.DONOR,
            themeSetting = ThemeSetting.SYSTEM,
            anonymousLeaderboard = false,
            defaultVisibility = PublicVisibility.FIRST_NAME_ONLY,
            hasCompletedWelcome = false,
            isLoggedIn = false
        )
    )

    val currentUser: StateFlow<User?> = preferences.flatMapLatest { prefs ->
        if (prefs.currentUserId.isBlank()) flowOf(null)
        else userRepo.observeUserById(prefs.currentUserId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val unreadNotificationsCount: StateFlow<Int> = preferences.flatMapLatest { prefs ->
        if (prefs.currentUserId.isBlank()) flowOf(0)
        else notificationRepo.getUnreadCount(prefs.currentUserId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _sessionNotice = MutableStateFlow<String?>(null)
    val sessionNotice: StateFlow<String?> = _sessionNotice.asStateFlow()

    init {
        if (tokenStorage != null) {
            viewModelScope.launch {
                tokenStorage.sessionExpiredEvents.collect {
                    _sessionNotice.value = "Your session has expired or was signed out. Please sign in again."
                }
            }
            viewModelScope.launch {
                tokenStorage.securityErrors.collect { err ->
                    _sessionNotice.value = err
                }
            }
        }
    }

    fun dismissSessionNotice() {
        _sessionNotice.value = null
    }

    fun setTheme(theme: ThemeSetting) {
        viewModelScope.launch {
            userPrefsRepo.setThemeSetting(theme)
        }
    }

    fun markWelcomeCompleted() {
        viewModelScope.launch {
            userPrefsRepo.setCompletedWelcome(true)
        }
    }

    fun logout(onComplete: () -> Unit = {}) {
        viewModelScope.launch {
            authRepo.logout()
            onComplete()
        }
    }
}

class DiscoverViewModel(
    private val assistanceRepo: RemoteAssistanceRepository
) : ViewModel() {

    data class FilterCriteria(
        val query: String = "",
        val category: AssistanceCategory? = null,
        val state: String? = null,
        val city: String? = null,
        val onlyUrgent: Boolean = false,
        val urgencyTier: UrgencyTier? = null,
        val verificationStatus: VerificationStatus? = null
    )

    private val _filterCriteria = MutableStateFlow(FilterCriteria())
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _hasMore = MutableStateFlow(false)
    val hasMore: StateFlow<Boolean> = _hasMore.asStateFlow()

    private var currentPage = 1

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val searchQuery: StateFlow<String> = _filterCriteria.map { it.query }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val selectedCategory: StateFlow<AssistanceCategory?> = _filterCriteria.map { it.category }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedState: StateFlow<String?> = _filterCriteria.map { it.state }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedCity: StateFlow<String?> = _filterCriteria.map { it.city }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val onlyUrgent: StateFlow<Boolean> = _filterCriteria.map { it.onlyUrgent }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val selectedUrgencyTier: StateFlow<UrgencyTier?> = _filterCriteria.map { it.urgencyTier }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedVerificationStatus: StateFlow<VerificationStatus?> = _filterCriteria.map { it.verificationStatus }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allRequests: StateFlow<List<AssistanceRequest>> = assistanceRepo.getAllRequests().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    // Strictly moderator-approved requests eligible for public Home & Discovery surfaces
    val approvedRequests: StateFlow<List<AssistanceRequest>> = allRequests.map { requests ->
        requests.filter { req ->
            req.moderationStatus == ModerationStatus.APPROVED &&
                req.assistanceStatus in listOf(
                    AssistanceStatus.AVAILABLE,
                    AssistanceStatus.CONTACT_REQUESTED,
                    AssistanceStatus.CONNECTED,
                    AssistanceStatus.ASSISTANCE_IN_PROGRESS,
                    AssistanceStatus.HELP_REPORTED
                )
        }.sortedWith(
            compareByDescending<AssistanceRequest> { it.urgencyScore }.thenBy { it.dueDate }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredRequests: StateFlow<List<AssistanceRequest>> = combine(
        approvedRequests, _filterCriteria
    ) { requests, filter ->
        requests.filter { req ->
            val matchesQuery = filter.query.isBlank() ||
                req.institutionName.contains(filter.query, ignoreCase = true) ||
                req.description.contains(filter.query, ignoreCase = true) ||
                req.city.contains(filter.query, ignoreCase = true) ||
                req.state.contains(filter.query, ignoreCase = true)

            val matchesCategory = filter.category == null || req.category == filter.category
            val matchesState = filter.state == null || req.state.equals(filter.state, ignoreCase = true)
            val matchesCity = filter.city == null || req.city.equals(filter.city, ignoreCase = true)
            val matchesUrgent = !filter.onlyUrgent ||
                req.urgencyTier == UrgencyTier.CRITICAL || req.urgencyTier == UrgencyTier.URGENT
            val matchesTier = filter.urgencyTier == null || req.urgencyTier == filter.urgencyTier
            val matchesVerification = filter.verificationStatus == null || req.verificationStatus == filter.verificationStatus

            matchesQuery && matchesCategory && matchesState && matchesCity && matchesUrgent && matchesTier && matchesVerification
        }.sortedWith(
            compareByDescending<AssistanceRequest> { it.urgencyScore }.thenBy { it.dueDate }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            currentPage = 1
            val f = _filterCriteria.value
            val result = assistanceRepo.refreshFeed(
                category = f.category?.name,
                state = f.state,
                city = f.city,
                urgencyTier = f.urgencyTier?.name,
                searchQuery = f.query.takeIf { it.isNotBlank() },
                page = 1
            )
            result.onSuccess { feed ->
                _hasMore.value = feed.hasMore
                currentPage = feed.page
            }.onFailure { err ->
                _hasMore.value = false
                _errorMessage.value = err.message ?: "Unable to load assistance requests."
            }
            _isLoading.value = false
        }
    }

    fun loadMore() {
        if (_isLoading.value || _isLoadingMore.value || !_hasMore.value) return
        viewModelScope.launch {
            _isLoadingMore.value = true
            val f = _filterCriteria.value
            val nextPage = currentPage + 1
            val result = assistanceRepo.refreshFeed(
                category = f.category?.name,
                state = f.state,
                city = f.city,
                urgencyTier = f.urgencyTier?.name,
                searchQuery = f.query.takeIf { it.isNotBlank() },
                page = nextPage
            )
            result.onSuccess { feed ->
                currentPage = feed.page
                _hasMore.value = feed.hasMore
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "Unable to load more assistance requests."
            }
            _isLoadingMore.value = false
        }
    }

    fun onSearchQueryChanged(q: String) {
        _filterCriteria.value = _filterCriteria.value.copy(query = q)
    }

    fun onCategorySelected(c: AssistanceCategory?) {
        val current = _filterCriteria.value.category
        _filterCriteria.value = _filterCriteria.value.copy(category = if (current == c) null else c)
        refresh()
    }

    fun onStateSelected(s: String?) {
        _filterCriteria.value = _filterCriteria.value.copy(state = s)
        refresh()
    }

    fun onCitySelected(c: String?) {
        _filterCriteria.value = _filterCriteria.value.copy(city = c)
        refresh()
    }

    fun toggleUrgent() {
        _filterCriteria.value = _filterCriteria.value.copy(onlyUrgent = !_filterCriteria.value.onlyUrgent)
    }

    fun onUrgencyTierSelected(tier: UrgencyTier?) {
        val current = _filterCriteria.value.urgencyTier
        _filterCriteria.value = _filterCriteria.value.copy(urgencyTier = if (current == tier) null else tier)
        refresh()
    }

    fun onVerificationStatusSelected(v: VerificationStatus?) {
        _filterCriteria.value = _filterCriteria.value.copy(verificationStatus = v)
    }

    fun clearFilters() {
        _filterCriteria.value = FilterCriteria()
        refresh()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RequestDetailViewModel(
    private val requestId: String,
    private val assistanceRepo: RemoteAssistanceRepository,
    private val contactRepo: RemoteContactRepository,
    private val moderationRepo: RemoteModerationRepository,
    private val userPrefsRepo: UserPreferencesRepository,
    private val userRepo: UserRepository
) : ViewModel() {

    val request: StateFlow<AssistanceRequest?> = assistanceRepo.observeRequestById(requestId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val myContactRequest: StateFlow<ContactRequest?> = combine(
        userPrefsRepo.userPreferences,
        contactRepo.getAllContactRequests()
    ) { prefs, contacts ->
        if (prefs.currentUserId.isBlank()) null
        else contacts
            .filter { it.assistanceRequestId == requestId && it.donorId == prefs.currentUserId }
            .maxByOrNull { it.createdAt }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val myContactConsent: StateFlow<ContactConsent?> = myContactRequest.flatMapLatest { cr ->
        if (cr == null) flowOf(null)
        else contactRepo.observeConsentForRequest(cr.id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _offerHelpResult = MutableStateFlow<String?>(null)
    val offerHelpResult = _offerHelpResult.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting = _isSubmitting.asStateFlow()

    sealed class AttachmentsUiState {
        data object Hidden : AttachmentsUiState()
        data object Loading : AttachmentsUiState()
        data class Loaded(val items: List<RequestImageMeta>) : AttachmentsUiState()
        data class Unauthorized(val message: String) : AttachmentsUiState()
        data class Unavailable(val message: String) : AttachmentsUiState()
        data class Error(val message: String) : AttachmentsUiState()
    }

    private val _attachmentsState = MutableStateFlow<AttachmentsUiState>(AttachmentsUiState.Hidden)
    val attachmentsState: StateFlow<AttachmentsUiState> = _attachmentsState.asStateFlow()

    private val _attachmentActionBusy = MutableStateFlow(false)
    val attachmentActionBusy: StateFlow<Boolean> = _attachmentActionBusy.asStateFlow()

    private val _attachmentActionNotice = MutableStateFlow<String?>(null)
    val attachmentActionNotice: StateFlow<String?> = _attachmentActionNotice.asStateFlow()

    private val _isRefreshingSharedContact = MutableStateFlow(false)
    val isRefreshingSharedContact: StateFlow<Boolean> = _isRefreshingSharedContact.asStateFlow()

    private val _sharedContactRefreshError = MutableStateFlow<String?>(null)
    val sharedContactRefreshError: StateFlow<String?> = _sharedContactRefreshError.asStateFlow()

    private val _ownContactPreferences = MutableStateFlow<RequestContactPreferences?>(null)
    val ownContactPreferences: StateFlow<RequestContactPreferences?> = _ownContactPreferences.asStateFlow()

    private val _isLoadingOwnContactPreferences = MutableStateFlow(false)
    val isLoadingOwnContactPreferences: StateFlow<Boolean> = _isLoadingOwnContactPreferences.asStateFlow()

    private val _billVisibilityUpdating = MutableStateFlow(false)
    val billVisibilityUpdating: StateFlow<Boolean> = _billVisibilityUpdating.asStateFlow()

    private val _moderationHistory = MutableStateFlow<List<ModerationDecisionRecord>>(emptyList())
    val moderationHistory: StateFlow<List<ModerationDecisionRecord>> = _moderationHistory.asStateFlow()

    // Strictly in-memory private document cache scoped to this ViewModel lifecycle (cleared onCleared)
    private val inMemoryDocumentCache = ConcurrentHashMap<String, DownloadedDocument>()

    private val _boostEligibility = MutableStateFlow<BoostEligibility?>(null)
    val boostEligibility: StateFlow<BoostEligibility?> = _boostEligibility.asStateFlow()

    init {
        refreshRequest()
    }

    fun refreshRequest() {
        viewModelScope.launch {
            _isLoading.value = true
            _loadError.value = null
            inMemoryDocumentCache.clear()
            val res = assistanceRepo.fetchRequestByIdResult(requestId)
            val fetchedReq = res.getOrNull()
            res.onFailure { err ->
                _loadError.value = err.message ?: "Unable to load assistance request right now."
            }
            val prefs = userPrefsRepo.userPreferences.first()
            val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
            val currentUser = viewerId?.let { userRepo.getUserById(it) }
            val viewerIsAdmin = currentUser?.userRoles?.contains(UserRole.ADMIN) == true

            if (viewerId != null) {
                contactRepo.refreshContacts()
                // Live shared-contact authorization check for accepted offers so revocations reflect immediately
                val acceptedOffer = contactRepo.getAllContactRequests().first()
                    .filter {
                        it.assistanceRequestId == requestId &&
                            it.donorId == viewerId &&
                            it.status == ContactRequestStatus.ACCEPTED
                    }
                    .maxByOrNull { it.createdAt }
                if (acceptedOffer != null) {
                    contactRepo.fetchAuthorizedSharedContact(acceptedOffer.id)
                }

                assistanceRepo.checkBoostEligibility(requestId).onSuccess {
                    _boostEligibility.value = it
                }
            }

            val targetReq = fetchedReq ?: request.value
            if (viewerId != null && targetReq != null && targetReq.beneficiaryId == viewerId) {
                loadOwnContactPreferencesInternal()
            } else {
                _ownContactPreferences.value = null
            }

            if (viewerId != null && targetReq != null && (targetReq.beneficiaryId == viewerId || viewerIsAdmin)) {
                assistanceRepo.fetchOwnerModerationHistory(requestId).onSuccess { items ->
                    _moderationHistory.value = items
                }
            } else {
                _moderationHistory.value = emptyList()
            }

            if (targetReq != null && RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(targetReq, viewerId, viewerIsAdmin)) {
                loadAttachmentsInternal(targetReq, viewerId, viewerIsAdmin)
            } else {
                _attachmentsState.value = AttachmentsUiState.Hidden
            }

            _isLoading.value = false
        }
    }

    fun refreshOwnContactPreferences() {
        viewModelScope.launch {
            val currentReq = request.value ?: assistanceRepo.getRequestById(requestId) ?: return@launch
            val prefs = userPrefsRepo.userPreferences.first()
            val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
            if (viewerId != null && currentReq.beneficiaryId == viewerId) {
                loadOwnContactPreferencesInternal()
            }
        }
    }

    private suspend fun loadOwnContactPreferencesInternal() {
        _isLoadingOwnContactPreferences.value = true
        assistanceRepo.fetchOwnRequestContactPreferences(requestId)
            .onSuccess { prefs ->
                _ownContactPreferences.value = prefs
            }
        _isLoadingOwnContactPreferences.value = false
    }

    fun setHelperBillVisibility(enabled: Boolean) {
        viewModelScope.launch {
            val currentReq = request.value ?: assistanceRepo.getRequestById(requestId) ?: return@launch
            val prefs = userPrefsRepo.userPreferences.first()
            val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
            if (viewerId == null || currentReq.beneficiaryId != viewerId) {
                _errorMessage.value = "Only the request beneficiary can change helper bill visibility."
                return@launch
            }
            if (RequestLifecyclePolicy.isTerminal(currentReq) && enabled) {
                _errorMessage.value = "Helper bill visibility cannot be enabled on a closed or completed request."
                return@launch
            }
            _billVisibilityUpdating.value = true
            _errorMessage.value = null
            assistanceRepo.updateBillVisibility(requestId, enabled)
                .onSuccess { resp ->
                    assistanceRepo.fetchRequestByIdResult(requestId)
                    _offerHelpResult.value = when {
                        !resp.helperBillVisibility ->
                            "Helper bill viewing disabled. Future helper access is blocked while your stored documents remain safely saved."
                        currentReq.moderationStatus != ModerationStatus.APPROVED ->
                            "Bill visibility preference saved. Helpers will only see attachments after human moderation approval."
                        else ->
                            "Helpers can now view supporting bill documents while this request remains active."
                    }
                }
                .onFailure { err ->
                    _errorMessage.value = err.message ?: "Could not update helper bill visibility."
                }
            _billVisibilityUpdating.value = false
        }
    }

    fun refreshAttachments() {
        viewModelScope.launch {
            val currentReq = request.value ?: assistanceRepo.getRequestById(requestId) ?: return@launch
            inMemoryDocumentCache.clear()
            val prefs = userPrefsRepo.userPreferences.first()
            val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
            val currentUser = viewerId?.let { userRepo.getUserById(it) }
            val viewerIsAdmin = currentUser?.userRoles?.contains(UserRole.ADMIN) == true
            if (!RequestLifecyclePolicy.canViewerAccessBillDocumentsUi(currentReq, viewerId, viewerIsAdmin)) {
                _attachmentsState.value = AttachmentsUiState.Hidden
                return@launch
            }
            loadAttachmentsInternal(currentReq, viewerId, viewerIsAdmin)
        }
    }

    private suspend fun loadAttachmentsInternal(
        targetReq: AssistanceRequest,
        viewerId: String?,
        viewerIsAdmin: Boolean
    ) {
        if (viewerId == null) {
            _attachmentsState.value = AttachmentsUiState.Unauthorized(
                "Sign in to view authorized bill documents."
            )
            return
        }
        _attachmentsState.value = AttachmentsUiState.Loading
        val isOwnerOrAdmin = viewerIsAdmin || targetReq.beneficiaryId == viewerId
        assistanceRepo.fetchRequestImages(requestId).fold(
            onSuccess = { items ->
                _attachmentsState.value = AttachmentsUiState.Loaded(items)
            },
            onFailure = { err ->
                val accessErr = err as? DocumentAccessException
                _attachmentsState.value = when {
                    accessErr != null && (accessErr.httpCode == 401 || accessErr.httpCode == 403) -> {
                        val msg = if (!isOwnerOrAdmin) {
                            when (accessErr.errorCode) {
                                "BILL_VISIBILITY_DISABLED" ->
                                    accessErr.message ?: "The beneficiary has kept supporting bill documents private for this request."
                                else ->
                                    accessErr.message ?: "Supporting bill documents are currently private or restricted on this request."
                            }
                        } else {
                            accessErr.message ?: "You do not have permission to view these documents."
                        }
                        AttachmentsUiState.Unauthorized(msg)
                    }
                    accessErr != null && accessErr.httpCode == 503 -> {
                        AttachmentsUiState.Unavailable(
                            accessErr.message ?: "Private bill document storage is currently unavailable."
                        )
                    }
                    else -> {
                        // Fall back to request's embedded metadata if already present for owner/admin
                        if (isOwnerOrAdmin && targetReq.images.isNotEmpty()) {
                            AttachmentsUiState.Loaded(targetReq.images)
                        } else {
                            AttachmentsUiState.Error(
                                err.message ?: "Could not load bill attachments. Tap Retry to try again."
                            )
                        }
                    }
                }
            }
        )
    }

    fun uploadAdditionalAttachments(results: List<Result<PreparedDocument>>) {
        viewModelScope.launch {
            val currentReq = request.value ?: assistanceRepo.getRequestById(requestId) ?: return@launch
            val prefs = userPrefsRepo.userPreferences.first()
            val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
            if (!RequestLifecyclePolicy.canOwnerManageAttachments(currentReq, viewerId)) {
                _errorMessage.value = "Attachments can only be added by the request owner while the request is editable."
                return@launch
            }
            if (results.isEmpty()) return@launch

            _attachmentActionBusy.value = true
            _attachmentActionNotice.value = null
            _errorMessage.value = null

            val existingRemote = (_attachmentsState.value as? AttachmentsUiState.Loaded)?.items
                ?: currentReq.images
            val acceptedLocal = mutableListOf<PreparedDocument>()
            val validationMessages = mutableListOf<String>()

            for (res in results) {
                val doc = res.getOrElse { err ->
                    validationMessages.add(err.message ?: "Could not read selected file.")
                    continue
                }
                val quotaCheck = DocumentUploadHelper.validateAttachmentQuotas(
                    existingLocal = acceptedLocal,
                    candidate = doc,
                    existingRemote = existingRemote
                )
                if (quotaCheck.isFailure) {
                    validationMessages.add(quotaCheck.exceptionOrNull()?.message ?: "Attachment limit reached.")
                    continue
                }
                acceptedLocal.add(doc)
            }

            var uploadedCount = 0
            val statusNotes = mutableListOf<String>()
            statusNotes.addAll(validationMessages)

            for (doc in acceptedLocal) {
                val outcome = assistanceRepo.uploadAttachmentIndividual(requestId, doc)
                when (outcome.status) {
                    AttachmentUploadStatus.UPLOADED -> uploadedCount++
                    AttachmentUploadStatus.UPLOADS_DISABLED,
                    AttachmentUploadStatus.AWAITING_BACKEND_PDF_SUPPORT,
                    AttachmentUploadStatus.FAILED -> {
                        outcome.message?.let { statusNotes.add("${doc.filename}: $it") }
                    }
                    else -> Unit
                }
            }

            if (uploadedCount > 0) {
                assistanceRepo.fetchRequestByIdResult(requestId)
                refreshAttachments()
                _offerHelpResult.value = "$uploadedCount bill attachment(s) uploaded."
            }
            if (statusNotes.isNotEmpty()) {
                _attachmentActionNotice.value = statusNotes.distinct().joinToString("\n")
            }
            _attachmentActionBusy.value = false
        }
    }

    fun deleteAttachment(imageId: String) {
        viewModelScope.launch {
            val currentReq = request.value ?: assistanceRepo.getRequestById(requestId) ?: return@launch
            val prefs = userPrefsRepo.userPreferences.first()
            val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
            if (!RequestLifecyclePolicy.canOwnerManageAttachments(currentReq, viewerId)) {
                _errorMessage.value = "Attachments cannot be removed from this request."
                return@launch
            }
            _attachmentActionBusy.value = true
            _errorMessage.value = null
            assistanceRepo.deleteRequestImage(requestId, imageId)
                .onSuccess {
                    inMemoryDocumentCache.keys.removeIf { it.startsWith("$imageId:") || it == imageId }
                    assistanceRepo.fetchRequestByIdResult(requestId)
                    _offerHelpResult.value = "Bill attachment removed."
                    refreshAttachments()
                }
                .onFailure { err ->
                    _errorMessage.value = err.message ?: "Could not remove bill attachment."
                }
            _attachmentActionBusy.value = false
        }
    }

    suspend fun downloadPrivateDocument(
        imageId: String,
        variant: String? = null
    ): Result<DownloadedDocument> {
        val prefs = userPrefsRepo.userPreferences.first()
        val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
        val currentReq = request.value
        val viewerIsAdmin = viewerId?.let { userRepo.getUserById(it)?.userRoles?.contains(UserRole.ADMIN) == true } == true
        val isOwnerOrAdmin = viewerIsAdmin || (viewerId != null && currentReq?.beneficiaryId == viewerId)

        val cacheKey = "$imageId:${variant ?: "display"}"
        if (isOwnerOrAdmin) {
            inMemoryDocumentCache[cacheKey]?.let { return Result.success(it) }
        }
        val result = assistanceRepo.downloadPrivateDocument(requestId, imageId, variant)
        result.onSuccess { downloaded ->
            if (isOwnerOrAdmin && inMemoryDocumentCache.size < 12) {
                inMemoryDocumentCache[cacheKey] = downloaded
            }
        }.onFailure { err ->
            val accessErr = err as? DocumentAccessException
            if (accessErr != null && (accessErr.httpCode == 401 || accessErr.httpCode == 403)) {
                inMemoryDocumentCache.clear()
                _attachmentsState.value = AttachmentsUiState.Unauthorized(
                    accessErr.message ?: "Bill viewing access is restricted or has been disabled by the beneficiary."
                )
            }
        }
        return result
    }

    fun clearAttachmentNotice() {
        _attachmentActionNotice.value = null
    }

    override fun onCleared() {
        inMemoryDocumentCache.clear()
        super.onCleared()
    }

    fun offerHelp(introductionMessage: String) {
        val currentReq = request.value ?: return
        viewModelScope.launch {
            _isSubmitting.value = true
            _errorMessage.value = null
            try {
                val prefs = userPrefsRepo.userPreferences.first()
                val donor = userRepo.getUserById(prefs.currentUserId)
                if (donor == null) {
                    _errorMessage.value = "Please sign in to offer assistance."
                    return@launch
                }

                val result = contactRepo.offerHelp(
                    donorId = donor.id,
                    donorName = donor.getEffectiveDisplayName(),
                    donorCity = donor.city,
                    beneficiaryId = currentReq.beneficiaryId,
                    requestId = currentReq.id,
                    introductionMessage = introductionMessage
                )

                if (result.isSuccess) {
                    _offerHelpResult.value =
                        "Your offer to help has been sent to ${currentReq.beneficiaryDisplayName}. Once accepted, they will choose which contact details to share with you."
                    contactRepo.refreshContacts()
                } else {
                    _errorMessage.value = result.exceptionOrNull()?.message ?: "Failed to send help offer."
                }
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "An unexpected error occurred."
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun refreshAuthorizedSharedContact(contactRequestId: String) {
        viewModelScope.launch {
            _isRefreshingSharedContact.value = true
            _sharedContactRefreshError.value = null
            contactRepo.refreshContacts()
            contactRepo.fetchAuthorizedSharedContact(contactRequestId)
                .onSuccess { shared ->
                    if (shared == null || !shared.hasAnyMethod()) {
                        val updatedConsent = contactRepo.observeConsentForRequest(contactRequestId).first()
                        _offerHelpResult.value = if (updatedConsent?.consentStatus == ConsentStatus.REVOKED) {
                            "Contact consent has been revoked by the beneficiary."
                        } else {
                            "Contact access status refreshed."
                        }
                    } else {
                        _offerHelpResult.value = "Authorized contact details verified."
                    }
                }
                .onFailure { err ->
                    val msg = err.message ?: "Contact details are currently unavailable."
                    _sharedContactRefreshError.value = msg
                    _errorMessage.value = msg
                }
            _isRefreshingSharedContact.value = false
        }
    }

    fun cancelMyOffer(contactRequestId: String) {
        viewModelScope.launch {
            _isSubmitting.value = true
            _errorMessage.value = null
            contactRepo.cancelContactRequest(contactRequestId)
                .onSuccess {
                    _offerHelpResult.value = "Your pending help offer was cancelled."
                }
                .onFailure { err ->
                    _errorMessage.value = err.message ?: "Could not cancel help offer."
                }
            _isSubmitting.value = false
        }
    }

    /**
     * Allows beneficiary to edit bill fields and private contact preferences on non-terminal requests
     * (including APPROVED active requests and NEEDS_CHANGES). Preserves exact dueDate timestamp when
     * `updatedDueDateMs` is null.
     */
    fun updateOwnRequestDetails(
        institutionName: String,
        outstandingAmount: Double,
        updatedDueDateMs: Long?,
        city: String,
        state: String,
        description: String,
        publicVisibility: PublicVisibility,
        contactPreferences: RequestContactPreferences? = null,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val existing = request.value ?: assistanceRepo.getRequestById(requestId) ?: return@launch
            val prefs = userPrefsRepo.userPreferences.first()
            val viewerId = prefs.currentUserId.takeIf { it.isNotBlank() }
            if (!RequestLifecyclePolicy.canOwnerEditRequest(existing, viewerId)) {
                _errorMessage.value = "This request can no longer be edited."
                return@launch
            }
            _isSubmitting.value = true
            _errorMessage.value = null
            val trimmedInstitution = institutionName.trim()
            val trimmedCity = city.trim()
            val trimmedState = state.trim()
            val trimmedDescription = description.trim()
            val criticalFactChanged =
                trimmedInstitution != existing.institutionName ||
                    outstandingAmount != existing.outstandingAmount ||
                    (updatedDueDateMs != null && updatedDueDateMs != existing.dueDate)

            assistanceRepo.updateRequestFields(
                requestId = existing.id,
                institutionName = trimmedInstitution,
                outstandingAmount = outstandingAmount,
                updatedDueDate = updatedDueDateMs,
                description = trimmedDescription,
                city = trimmedCity,
                state = trimmedState,
                publicVisibility = publicVisibility,
                contactPreferences = contactPreferences
            )
                .onSuccess {
                    if (contactPreferences != null) {
                        _ownContactPreferences.value = contactPreferences
                    }
                    _offerHelpResult.value = when {
                        existing.moderationStatus == ModerationStatus.NEEDS_CHANGES ->
                            "Request updated and resubmitted for moderation review."
                        existing.moderationStatus == ModerationStatus.APPROVED && criticalFactChanged ->
                            "Request updated and queued for quick moderation re-review."
                        else ->
                            "Request details updated."
                    }
                    refreshRequest()
                    onSuccess()
                }
                .onFailure { err ->
                    _errorMessage.value = err.message ?: "Could not update assistance request."
                }
            _isSubmitting.value = false
        }
    }

    fun updateOwnRequest(
        institutionName: String,
        outstandingAmount: Double,
        dueDateDays: Long,
        city: String,
        state: String,
        description: String,
        publicVisibility: PublicVisibility,
        onSuccess: () -> Unit = {}
    ) = updateOwnRequestDetails(
        institutionName = institutionName,
        outstandingAmount = outstandingAmount,
        updatedDueDateMs = System.currentTimeMillis() + (dueDateDays.coerceIn(0L, 365L) * 86_400_000L),
        city = city,
        state = state,
        description = description,
        publicVisibility = publicVisibility,
        contactPreferences = null,
        onSuccess = onSuccess
    )

    fun closeOwnRequest(withdraw: Boolean = false) {
        viewModelScope.launch {
            _isSubmitting.value = true
            val status = if (withdraw) AssistanceStatus.WITHDRAWN else AssistanceStatus.CLOSED
            val res = assistanceRepo.updateRequestStatus(requestId, status)
            res.onSuccess {
                _offerHelpResult.value = if (withdraw) "Request withdrawn." else "Request marked as closed."
                refreshRequest()
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "Could not update request status."
            }
            _isSubmitting.value = false
        }
    }

    fun reportRequest(category: ReportCategory, description: String, onComplete: () -> Unit) {
        viewModelScope.launch {
            val prefs = userPrefsRepo.userPreferences.first()
            val currentReq = request.value ?: return@launch
            val res = moderationRepo.submitReportWithReceipt(
                reporterId = prefs.currentUserId,
                reportedUserId = currentReq.beneficiaryId,
                requestId = currentReq.id,
                category = category,
                description = description
            )
            res.onSuccess { receipt ->
                _offerHelpResult.value =
                    "Thank you. Safety report #${receipt.id.take(8)} (${receipt.status}) has been submitted for moderator review."
                onComplete()
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "Could not submit safety report."
            }
        }
    }

    fun dismissResult() {
        _offerHelpResult.value = null
        _errorMessage.value = null
    }
}

class CreateRequestViewModel(
    private val assistanceRepo: RemoteAssistanceRepository,
    private val userPrefsRepo: UserPreferencesRepository,
    private val userRepo: UserRepository
) : ViewModel() {

    var currentStep = MutableStateFlow(1)
        private set

    val selectedCategory = MutableStateFlow<AssistanceCategory?>(null)
    val beneficiaryRelation = MutableStateFlow(BeneficiaryRelation.SELF)
    val familyMemberName = MutableStateFlow("")
    val institutionName = MutableStateFlow("")
    val billReference = MutableStateFlow("")
    val billAmount = MutableStateFlow("")
    val outstandingAmount = MutableStateFlow("")
    val dueDateDays = MutableStateFlow("7")
    val city = MutableStateFlow("")
    val state = MutableStateFlow("")
    val description = MutableStateFlow("")

    val publicProfileMode = MutableStateFlow(PublicVisibility.FIRST_NAME_ONLY)
    val helperBillVisibility = MutableStateFlow(false)
    val whatsappNumber = MutableStateFlow("")
    val alternativeEmail = MutableStateFlow("")
    val instagramProfile = MutableStateFlow("")
    val facebookProfile = MutableStateFlow("")
    val confirmationChecked = MutableStateFlow(false)

    data class SelectedAttachmentItem(
        val document: PreparedDocument,
        val uploadStatus: AttachmentUploadStatus = AttachmentUploadStatus.PENDING,
        val statusMessage: String? = null
    )

    val selectedAttachments = MutableStateFlow<List<SelectedAttachmentItem>>(emptyList())
    val attachmentError = MutableStateFlow<String?>(null)
    val isPreparingAttachments = MutableStateFlow(false)
    val uploadProgressText = MutableStateFlow<String?>(null)
    val isRetryingUploads = MutableStateFlow(false)

    val formError = MutableStateFlow<String?>(null)
    val isSubmitting = MutableStateFlow(false)
    val isSubmitted = MutableStateFlow(false)
    val createdRequestId = MutableStateFlow<String?>(null)
    val boostEligibilityAfterSubmit = MutableStateFlow<BoostEligibility?>(null)

    // Stable per-draft key so network retries never create duplicate assistance requests
    private var submissionIdempotencyKey: String = UUID.randomUUID().toString()

    init {
        viewModelScope.launch {
            val prefs = userPrefsRepo.userPreferences.first()
            val user = userRepo.getUserById(prefs.currentUserId)
            if (user != null) {
                if (city.value.isBlank()) city.value = user.city
                if (state.value.isBlank()) state.value = user.state
                publicProfileMode.value = user.publicVisibility
            }
        }
    }

    fun setPreparingAttachments(preparing: Boolean) {
        isPreparingAttachments.value = preparing
    }

    fun addPreparedAttachments(results: List<Result<PreparedDocument>>) {
        if (results.isEmpty()) return
        val currentList = selectedAttachments.value.toMutableList()
        val errors = mutableListOf<String>()

        for (result in results) {
            val doc = result.getOrElse { err ->
                errors.add(err.message ?: "Could not add selected file.")
                continue
            }
            val alreadyAdded = currentList.any {
                it.document.filename.equals(doc.filename, ignoreCase = true) &&
                    it.document.sizeBytes == doc.sizeBytes
            }
            if (alreadyAdded) {
                errors.add("\"${doc.filename}\" is already attached.")
                continue
            }
            val quotaResult = DocumentUploadHelper.validateAttachmentQuotas(
                existingLocal = currentList.map { it.document },
                candidate = doc
            )
            if (quotaResult.isFailure) {
                errors.add(quotaResult.exceptionOrNull()?.message ?: "Attachment limit reached.")
                continue
            }
            currentList.add(SelectedAttachmentItem(document = doc))
        }

        selectedAttachments.value = currentList
        attachmentError.value = errors.distinct().takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    fun removeAttachment(localId: String) {
        selectedAttachments.value = selectedAttachments.value.filterNot { it.document.localId == localId }
        attachmentError.value = null
    }

    fun clearAttachmentError() {
        attachmentError.value = null
    }

    fun nextStep(): Boolean {
        formError.value = null
        when (currentStep.value) {
            1 -> {
                if (selectedCategory.value == null) {
                    formError.value = "Please select an assistance category."
                    return false
                }
                currentStep.value = 2
                return true
            }
            2 -> {
                if (beneficiaryRelation.value != BeneficiaryRelation.SELF && familyMemberName.value.trim().length < 2) {
                    formError.value = "Please enter the immediate family member's first name or relationship label."
                    return false
                }
                if (institutionName.value.trim().length < 2) {
                    formError.value = "Please enter the institution or biller name."
                    return false
                }
                if (billReference.value.trim().length < 2) {
                    formError.value = "Please enter the bill reference / account number."
                    return false
                }
                val bill = billAmount.value.toDoubleOrNull() ?: 0.0
                val outstanding = outstandingAmount.value.toDoubleOrNull() ?: 0.0
                if (bill <= 0) {
                    formError.value = "Bill amount must be greater than ₹0."
                    return false
                }
                if (outstanding <= 0 || outstanding > bill) {
                    formError.value = "Outstanding amount must be between ₹1 and the total bill amount."
                    return false
                }
                val days = dueDateDays.value.toLongOrNull()
                if (days == null || days < 0 || days > 365) {
                    formError.value = "Please enter a valid number of days until due date (0–365)."
                    return false
                }
                if (city.value.isBlank() || state.value.isBlank()) {
                    formError.value = "Please enter your city and state."
                    return false
                }
                if (description.value.trim().length < 15) {
                    formError.value = "Please provide an explanation of need (at least 15 characters)."
                    return false
                }
                currentStep.value = 3
                return true
            }
            3 -> {
                currentStep.value = 4
                return true
            }
            4 -> {
                val contactValidation = ContactActionHelper.validatePreferredContactDetails(
                    whatsappRaw = whatsappNumber.value,
                    alternativeEmailRaw = alternativeEmail.value,
                    instagramRaw = instagramProfile.value,
                    facebookRaw = facebookProfile.value
                )
                if (contactValidation.isFailure) {
                    formError.value = contactValidation.exceptionOrNull()?.message
                        ?: "Please enter at least one valid primary contact method (WhatsApp or alternative email)."
                    return false
                }
                currentStep.value = 5
                return true
            }
            5 -> {
                if (!confirmationChecked.value) {
                    formError.value = "You must confirm that the entered details are accurate."
                    return false
                }
                submitRequest()
                return true
            }
        }
        return false
    }

    fun prevStep() {
        if (currentStep.value > 1 && !isSubmitting.value) {
            currentStep.value -= 1
            formError.value = null
        }
    }

    private fun submitRequest() {
        if (isSubmitting.value) return
        viewModelScope.launch {
            isSubmitting.value = true
            formError.value = null
            uploadProgressText.value = "Submitting request details..."
            try {
                val prefs = userPrefsRepo.userPreferences.first()
                val user = userRepo.getUserById(prefs.currentUserId)
                if (user == null) {
                    formError.value = "Please sign in before submitting an assistance request."
                    return@launch
                }

                // Preserve already-created request ID if user retries after a partial attachment issue
                val requestId = createdRequestId.value ?: run {
                    val bill = billAmount.value.toDoubleOrNull() ?: 0.0
                    val outstanding = outstandingAmount.value.toDoubleOrNull() ?: bill
                    val days = dueDateDays.value.toLongOrNull() ?: 7L
                    val dueDateMs = System.currentTimeMillis() + (days * 86_400_000L)
                    val formattedDescription = BeneficiaryRelationFormat.encode(
                        relation = beneficiaryRelation.value,
                        familyMemberLabel = familyMemberName.value,
                        rawDescription = description.value
                    )

                    val contactPrefs = ContactActionHelper.validatePreferredContactDetails(
                        whatsappRaw = whatsappNumber.value,
                        alternativeEmailRaw = alternativeEmail.value,
                        instagramRaw = instagramProfile.value,
                        facebookRaw = facebookProfile.value
                    ).getOrElse { err ->
                        formError.value = err.message ?: "Please enter at least one valid primary contact method."
                        return@launch
                    }

                    val req = AssistanceRequest(
                        id = "",
                        beneficiaryId = user.id,
                        beneficiaryDisplayName = user.getEffectiveDisplayName(),
                        category = selectedCategory.value ?: AssistanceCategory.OTHER,
                        institutionName = institutionName.value.trim(),
                        billReference = billReference.value.trim(),
                        billAmount = bill,
                        outstandingAmount = outstanding,
                        dueDate = dueDateMs,
                        description = formattedDescription,
                        city = city.value.trim(),
                        state = state.value.trim(),
                        helperBillVisibility = helperBillVisibility.value,
                        publicVisibility = publicProfileMode.value,
                        contactPreferences = contactPrefs
                    )

                    val createRes = assistanceRepo.createRequestWithIdempotency(req, submissionIdempotencyKey)
                    val newId = createRes.getOrElse { err ->
                        formError.value = err.message ?: "Could not submit assistance request."
                        return@launch
                    }
                    createdRequestId.value = newId
                    newId
                }

                if (selectedAttachments.value.isNotEmpty()) {
                    uploadPendingAttachments(requestId)
                }

                // Check server-side eligibility (will only become eligible after moderator approval & if feature flag is ON)
                assistanceRepo.checkBoostEligibility(requestId).onSuccess { eligibility ->
                    if (eligibility.eligible) {
                        boostEligibilityAfterSubmit.value = eligibility
                    }
                }

                currentStep.value = 6
                isSubmitted.value = true
            } finally {
                uploadProgressText.value = null
                isSubmitting.value = false
            }
        }
    }

    fun retryFailedUploads() {
        val requestId = createdRequestId.value ?: return
        if (isRetryingUploads.value || isSubmitting.value) return
        viewModelScope.launch {
            isRetryingUploads.value = true
            try {
                uploadPendingAttachments(requestId)
            } finally {
                uploadProgressText.value = null
                isRetryingUploads.value = false
            }
        }
    }

    private suspend fun uploadPendingAttachments(requestId: String) {
        val items = selectedAttachments.value
        val targets = items.filter {
            it.uploadStatus == AttachmentUploadStatus.PENDING ||
                it.uploadStatus == AttachmentUploadStatus.FAILED ||
                it.uploadStatus == AttachmentUploadStatus.UPLOADS_DISABLED
        }
        if (targets.isEmpty()) return

        targets.forEachIndexed { index, item ->
            uploadProgressText.value = "Uploading attachment ${index + 1} of ${targets.size}: ${item.document.filename}"
            updateAttachmentState(item.document.localId, AttachmentUploadStatus.UPLOADING, "Uploading...")

            val outcome = assistanceRepo.uploadAttachmentIndividual(requestId, item.document)
            updateAttachmentState(item.document.localId, outcome.status, outcome.message)
        }

        // Refresh request cache if at least one attachment succeeded
        if (selectedAttachments.value.any { it.uploadStatus == AttachmentUploadStatus.UPLOADED }) {
            assistanceRepo.fetchRequestByIdResult(requestId)
        }
    }

    private fun updateAttachmentState(
        localId: String,
        status: AttachmentUploadStatus,
        message: String?
    ) {
        selectedAttachments.value = selectedAttachments.value.map { item ->
            if (item.document.localId == localId) {
                item.copy(uploadStatus = status, statusMessage = message)
            } else {
                item
            }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModel(
    private val contactRepo: RemoteContactRepository,
    private val assistanceRecordRepo: RemoteAssistanceRecordRepository,
    private val notificationRepo: RemoteNotificationRepository,
    private val userPrefsRepo: UserPreferencesRepository,
    private val assistanceRepo: RemoteAssistanceRepository
) : ViewModel() {

    val preferences = userPrefsRepo.userPreferences.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserPreferences("", UserRole.DONOR, ThemeSetting.SYSTEM, false, PublicVisibility.FIRST_NAME_ONLY)
    )

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _refreshError = MutableStateFlow<String?>(null)
    val refreshError: StateFlow<String?> = _refreshError.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _refreshingContactIds = MutableStateFlow<Set<String>>(emptySet())
    val refreshingContactIds: StateFlow<Set<String>> = _refreshingContactIds.asStateFlow()

    private val _contactRefreshErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val contactRefreshErrors: StateFlow<Map<String, String>> = _contactRefreshErrors.asStateFlow()

    val receivedContactRequests: StateFlow<List<ContactRequest>> = preferences.combine(
        contactRepo.getAllContactRequests()
    ) { prefs, requests ->
        if (prefs.currentUserId.isBlank()) emptyList()
        else requests.filter { it.beneficiaryId == prefs.currentUserId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sentContactRequests: StateFlow<List<ContactRequest>> = preferences.combine(
        contactRepo.getAllContactRequests()
    ) { prefs, requests ->
        if (prefs.currentUserId.isBlank()) emptyList()
        else requests.filter { it.donorId == prefs.currentUserId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val consentsByContactRequestId: StateFlow<Map<String, ContactConsent>> =
        contactRepo.observeAllConsents()
            .map { list -> list.associateBy { it.contactRequestId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val mySubmittedRequests: StateFlow<List<AssistanceRequest>> = preferences.flatMapLatest { prefs ->
        if (prefs.currentUserId.isBlank()) flowOf(emptyList())
        else assistanceRepo.getRequestsByBeneficiary(prefs.currentUserId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<NotificationItem>> = preferences.flatMapLatest { prefs ->
        if (prefs.currentUserId.isBlank()) flowOf(emptyList())
        else notificationRepo.getNotificationsForUser(prefs.currentUserId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allRecords: StateFlow<List<AssistanceRecord>> = assistanceRecordRepo.getAllRecords().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    fun refreshAll() {
        viewModelScope.launch {
            _isRefreshing.value = true
            _refreshError.value = null
            val r1 = contactRepo.refreshContacts()
            val r2 = assistanceRecordRepo.refreshRecords()
            val r3 = notificationRepo.refreshNotifications()
            val r4 = assistanceRepo.refreshMyRequests()
            notificationRepo.fetchServerUnreadCount()
            if (r1.isFailure && r2.isFailure && r3.isFailure && r4.isFailure) {
                _refreshError.value = r1.exceptionOrNull()?.message
                    ?: "Cannot reach Shyaam server right now. Showing last cached data."
            }
            _isRefreshing.value = false
        }
    }

    /**
     * Step 1: Accept an offer without automatically revealing contact details.
     */
    fun acceptOffer(
        contactRequestId: String,
        onAccepted: (ContactRequest) -> Unit = {}
    ) {
        viewModelScope.launch {
            contactRepo.acceptOfferOnly(contactRequestId)
                .onSuccess { accepted ->
                    _statusMessage.value = "Offer accepted. Choose which contact details to share with ${accepted.donorName}."
                    onAccepted(accepted)
                }
                .onFailure { _statusMessage.value = it.message ?: "Could not accept offer." }
        }
    }

    /**
     * Step 2: Explicitly share selected configured contact methods with one specific helper.
     */
    fun shareContactMethods(
        contactRequestId: String,
        channels: List<CommunicationChannel>
    ) {
        viewModelScope.launch {
            contactRepo.grantContactConsent(contactRequestId, channels)
                .onSuccess {
                    _statusMessage.value = "Selected contact details shared with this helper."
                }
                .onFailure { _statusMessage.value = it.message ?: "Could not share contact details." }
        }
    }

    fun acceptContactRequest(
        requestId: String,
        channels: List<CommunicationChannel>,
        sharedContact: String
    ) {
        viewModelScope.launch {
            contactRepo.acceptContactRequest(requestId, channels, sharedContact)
                .onSuccess { _statusMessage.value = "Contact consent granted." }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun rejectContactRequest(requestId: String) {
        viewModelScope.launch {
            contactRepo.rejectContactRequest(requestId)
                .onSuccess { _statusMessage.value = "Offer declined. No contact information was shared." }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun cancelContactRequest(requestId: String) {
        viewModelScope.launch {
            contactRepo.cancelContactRequest(requestId)
                .onSuccess { _statusMessage.value = "Offer cancelled." }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun revokeConsent(contactRequestId: String) {
        viewModelScope.launch {
            contactRepo.revokeConsent(contactRequestId)
                .onSuccess { _statusMessage.value = "Contact-sharing consent revoked. Future access through Shyaam is now blocked." }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun refreshAuthorizedSharedContact(contactRequestId: String) {
        viewModelScope.launch {
            _refreshingContactIds.value = _refreshingContactIds.value + contactRequestId
            _contactRefreshErrors.value = _contactRefreshErrors.value - contactRequestId
            contactRepo.refreshContacts()
            contactRepo.fetchAuthorizedSharedContact(contactRequestId)
                .onSuccess { shared ->
                    _statusMessage.value = if (shared != null && shared.hasAnyMethod()) {
                        "Authorized contact details verified."
                    } else {
                        "Contact access status refreshed."
                    }
                }
                .onFailure { err ->
                    val msg = err.message ?: "Contact details are unavailable."
                    _contactRefreshErrors.value = _contactRefreshErrors.value + (contactRequestId to msg)
                    _statusMessage.value = msg
                }
            _refreshingContactIds.value = _refreshingContactIds.value - contactRequestId
        }
    }

    fun reportAssistance(
        assistanceRequestId: String,
        amount: Double,
        evidence: String?
    ) {
        viewModelScope.launch {
            val prefs = preferences.value
            val req = assistanceRepo.getRequestById(assistanceRequestId)
            if (req == null) {
                _statusMessage.value = "Could not load assistance request details to submit settlement report."
                return@launch
            }
            assistanceRecordRepo.reportAssistanceProvided(
                assistanceRequestId = assistanceRequestId,
                donorId = prefs.currentUserId,
                donorName = "",
                beneficiaryId = req.beneficiaryId,
                amount = amount,
                evidenceReference = evidence
            ).onSuccess {
                _statusMessage.value = "Assistance reported. Waiting for beneficiary confirmation."
                refreshAll()
            }.onFailure {
                _statusMessage.value = it.message ?: "Could not report assistance."
            }
        }
    }

    fun confirmAssistance(recordId: String, confirmed: Boolean) {
        viewModelScope.launch {
            assistanceRecordRepo.respondToAssistanceConfirmation(
                recordId = recordId,
                status = if (confirmed) ConfirmationStatus.MUTUALLY_CONFIRMED else ConfirmationStatus.DISPUTED
            ).onSuccess {
                _statusMessage.value = if (confirmed) "Assistance mutually confirmed!" else "Dispute recorded for review."
                refreshAll()
            }.onFailure {
                _statusMessage.value = it.message ?: "Could not submit confirmation."
            }
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch { notificationRepo.markAsRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            val uid = preferences.value.currentUserId
            if (uid.isNotBlank()) notificationRepo.markAllAsRead(uid)
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}

class LeaderboardViewModel(
    private val assistanceRecordRepo: RemoteAssistanceRecordRepository,
    private val userPrefsRepo: UserPreferencesRepository
) : ViewModel() {
    private val _scope = MutableStateFlow("National")
    val scope = _scope.asStateFlow()

    private val _category = MutableStateFlow("Champions")
    val category = _category.asStateFlow()

    private val _period = MutableStateFlow("All time")
    val period = _period.asStateFlow()

    private val _location = MutableStateFlow<String?>(null)
    val location = _location.asStateFlow()

    private val _refreshTick = MutableStateFlow(0)
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    val preferences = userPrefsRepo.userPreferences.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserPreferences("", UserRole.DONOR, ThemeSetting.SYSTEM, false, PublicVisibility.FIRST_NAME_ONLY)
    )

    data class LeaderboardFilter(
        val scope: String,
        val category: String,
        val period: String,
        val location: String?,
        val tick: Int
    )

    val leaderboardEntries: StateFlow<List<LeaderboardEntry>> = combine(
        _scope, _category, _period, _location, _refreshTick
    ) { s, c, p, loc, t ->
        LeaderboardFilter(s, c, p, loc, t)
    }.map { filter ->
        _isLoading.value = true
        val list = assistanceRecordRepo.getLeaderboard(
            scope = filter.scope,
            category = filter.category,
            period = filter.period,
            location = filter.location
        ).first()
        _isLoading.value = false
        list
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun refresh() {
        _refreshTick.value += 1
    }

    fun setScope(s: String) {
        _scope.value = s
        if (s.equals("National", ignoreCase = true)) {
            _location.value = null
        }
    }

    fun setCategory(c: String) { _category.value = c }
    fun setPeriod(p: String) { _period.value = p }
    fun setLocation(loc: String?) { _location.value = loc }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModel(
    private val userPrefsRepo: UserPreferencesRepository,
    private val userRepo: UserRepository,
    private val authRepo: AuthRepository,
    private val recordRepo: RemoteAssistanceRecordRepository
) : ViewModel() {

    val preferences = userPrefsRepo.userPreferences.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserPreferences("", UserRole.DONOR, ThemeSetting.SYSTEM, false, PublicVisibility.FIRST_NAME_ONLY)
    )

    val currentUser: StateFlow<User?> = preferences.flatMapLatest { prefs ->
        if (prefs.currentUserId.isBlank()) flowOf(null)
        else userRepo.observeUserById(prefs.currentUserId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _donorAchievements = MutableStateFlow<List<DonorAchievement>>(emptyList())
    val donorAchievements: StateFlow<List<DonorAchievement>> = _donorAchievements.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    fun refreshProfileAndAchievements() {
        viewModelScope.launch {
            authRepo.refreshCurrentUser()
            val uid = preferences.value.currentUserId
            if (uid.isNotBlank()) {
                recordRepo.fetchMyAchievements(uid).onSuccess {
                    _donorAchievements.value = it
                }
            } else {
                _donorAchievements.value = emptyList()
            }
        }
    }

    fun updateProfileDetails(fullName: String, displayName: String, mobile: String, city: String, state: String) {
        viewModelScope.launch {
            _isBusy.value = true
            authRepo.updateProfile(
                fullName = fullName.trim().takeIf { it.isNotBlank() },
                displayName = displayName.trim().takeIf { it.isNotBlank() },
                mobileNumber = mobile.trim().takeIf { it.isNotBlank() },
                city = city.trim().takeIf { it.isNotBlank() },
                state = state.trim().takeIf { it.isNotBlank() }
            ).onSuccess {
                _feedbackMessage.value = "Profile updated."
            }.onFailure {
                _feedbackMessage.value = it.message ?: "Failed to update profile."
            }
            _isBusy.value = false
        }
    }

    fun updateVisibility(visibility: PublicVisibility) {
        viewModelScope.launch {
            authRepo.updateProfile(publicVisibility = visibility)
                .onFailure { _feedbackMessage.value = it.message }
        }
    }

    fun updateTheme(theme: ThemeSetting) {
        viewModelScope.launch {
            userPrefsRepo.setThemeSetting(theme)
        }
    }

    fun updateRecognitionPreference(preference: RecognitionPreferenceType) {
        viewModelScope.launch {
            authRepo.updateProfile(recognitionPreference = preference)
                .onSuccess { _feedbackMessage.value = "Recognition preference saved." }
                .onFailure { _feedbackMessage.value = it.message }
        }
    }

    fun changePassword(currentPassword: String, newPassword: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            authRepo.changePassword(currentPassword, newPassword)
                .onSuccess { msg ->
                    _feedbackMessage.value = msg
                    onSuccess()
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Could not update password."
                }
            _isBusy.value = false
        }
    }

    fun deleteAccount(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            authRepo.deleteAccount()
                .onSuccess { onDeleted() }
                .onFailure { err -> _feedbackMessage.value = err.message ?: "Could not delete account." }
            _isBusy.value = false
        }
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }
}

class AdminDashboardViewModel(
    private val moderationRepo: RemoteModerationRepository,
    private val assistanceRepo: RemoteAssistanceRepository,
    private val userRepo: RemoteUserRepository,
    private val authRepo: AuthRepository
) : ViewModel() {

    private val _metrics = MutableStateFlow(AdminOverviewMetrics())
    val metrics: StateFlow<AdminOverviewMetrics> = _metrics.asStateFlow()

    private val _users = MutableStateFlow<List<User>>(emptyList())
    val users: StateFlow<List<User>> = _users.asStateFlow()

    private val _requests = MutableStateFlow<List<AssistanceRequest>>(emptyList())
    val requests: StateFlow<List<AssistanceRequest>> = _requests.asStateFlow()

    private val _reports = MutableStateFlow<List<UserReport>>(emptyList())
    val reports: StateFlow<List<UserReport>> = _reports.asStateFlow()

    private val _auditEvents = MutableStateFlow<List<AuditEvent>>(emptyList())
    val auditEvents: StateFlow<List<AuditEvent>> = _auditEvents.asStateFlow()

    private val _adsConfig = MutableStateFlow(RemoteAdConfig())
    val adsConfig: StateFlow<RemoteAdConfig> = _adsConfig.asStateFlow()

    private val _selectedModerationFilter = MutableStateFlow<ModerationStatus?>(null)
    val selectedModerationFilter: StateFlow<ModerationStatus?> = _selectedModerationFilter.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    sealed class AdminDocumentViewerState {
        data object Closed : AdminDocumentViewerState()
        data class LoadingList(val request: AssistanceRequest) : AdminDocumentViewerState()
        data class Ready(val request: AssistanceRequest, val items: List<RequestImageMeta>) : AdminDocumentViewerState()
        data class Empty(val request: AssistanceRequest, val message: String) : AdminDocumentViewerState()
        data class Error(val request: AssistanceRequest, val message: String) : AdminDocumentViewerState()
    }

    private val _documentViewerState = MutableStateFlow<AdminDocumentViewerState>(AdminDocumentViewerState.Closed)
    val documentViewerState: StateFlow<AdminDocumentViewerState> = _documentViewerState.asStateFlow()

    init {
        refreshAll()
    }

    fun setModerationFilter(status: ModerationStatus?) {
        _selectedModerationFilter.value = status
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            moderationRepo.fetchAdminRequests(status)
                .onSuccess { _requests.value = it }
                .onFailure { _errorMessage.value = it.message ?: "Failed to load moderation queue." }
            _isLoading.value = false
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            moderationRepo.fetchAdminOverview()
                .onSuccess { _metrics.value = it }
                .onFailure { _errorMessage.value = it.message ?: "Administrator access required." }
            moderationRepo.fetchAdminUsers().onSuccess { _users.value = it }
            moderationRepo.fetchAdminRequests(_selectedModerationFilter.value)
                .onSuccess { _requests.value = it }
            moderationRepo.fetchAdminReports().onSuccess { _reports.value = it }
            moderationRepo.fetchAdminAuditLogs().onSuccess { _auditEvents.value = it }
            moderationRepo.fetchAdminAdsConfig()
                .onSuccess { _adsConfig.value = it }
                .onFailure {
                    authRepo.fetchRemoteAdConfig().onSuccess { _adsConfig.value = it }
                }
            _isLoading.value = false
        }
    }

    fun moderateRequest(requestId: String, verificationStatus: VerificationStatus) {
        viewModelScope.launch {
            assistanceRepo.updateVerificationStatus(requestId, verificationStatus)
                .onFailure { _errorMessage.value = it.message ?: "Moderation action failed." }
            refreshAll()
        }
    }

    fun moderateRequestDecision(requestId: String, decision: ModerationStatus, note: String? = null) {
        viewModelScope.launch {
            _errorMessage.value = null
            assistanceRepo.moderateRequest(requestId, decision, note)
                .onFailure { _errorMessage.value = it.message ?: "Moderation decision failed." }
            refreshAll()
        }
    }

    fun loadModerationHistory(
        requestId: String,
        onResult: (Result<List<ModerationDecisionRecord>>) -> Unit
    ) {
        viewModelScope.launch {
            onResult(moderationRepo.fetchRequestModerationHistory(requestId))
        }
    }

    fun openAdminDocumentViewer(request: AssistanceRequest) {
        viewModelScope.launch {
            _documentViewerState.value = AdminDocumentViewerState.LoadingList(request)
            assistanceRepo.fetchRequestImages(request.id).fold(
                onSuccess = { items ->
                    _documentViewerState.value = if (items.isNotEmpty()) {
                        AdminDocumentViewerState.Ready(request, items)
                    } else {
                        AdminDocumentViewerState.Empty(
                            request,
                            "No private bill attachments are currently stored for this request."
                        )
                    }
                },
                onFailure = { err ->
                    val accessErr = err as? DocumentAccessException
                    _documentViewerState.value = when {
                        accessErr != null && (accessErr.httpCode == 401 || accessErr.httpCode == 403) -> {
                            AdminDocumentViewerState.Error(
                                request,
                                accessErr.message ?: "Administrator authorization is required to inspect private bill documents."
                            )
                        }
                        accessErr != null && accessErr.httpCode == 503 -> {
                            AdminDocumentViewerState.Error(
                                request,
                                accessErr.message ?: "Private bill document storage is currently unavailable."
                            )
                        }
                        request.images.isNotEmpty() -> {
                            AdminDocumentViewerState.Ready(request, request.images)
                        }
                        else -> {
                            AdminDocumentViewerState.Error(
                                request,
                                err.message ?: "Could not load private bill attachments for review."
                            )
                        }
                    }
                }
            )
        }
    }

    fun closeAdminDocumentViewer() {
        _documentViewerState.value = AdminDocumentViewerState.Closed
    }

    fun loadPrivateImage(requestId: String, imageId: String, onResult: (Result<ByteArray>) -> Unit) {
        viewModelScope.launch {
            onResult(assistanceRepo.downloadPrivateImage(requestId, imageId))
        }
    }

    suspend fun loadPrivateDocument(requestId: String, imageId: String): Result<DownloadedDocument> =
        assistanceRepo.downloadPrivateDocument(requestId, imageId)

    fun setUserStatus(userId: String, status: AccountStatus) {
        viewModelScope.launch {
            _errorMessage.value = null
            userRepo.updateUserStatusResult(userId, status)
                .onFailure { _errorMessage.value = it.message ?: "Could not update user status." }
            refreshAll()
        }
    }

    fun resolveReport(reportId: String, status: String) {
        viewModelScope.launch {
            _errorMessage.value = null
            moderationRepo.updateReportStatus(reportId, status)
                .onFailure { _errorMessage.value = it.message ?: "Could not update report status." }
            refreshAll()
        }
    }

    fun toggleRemoteAdFlag(patch: AdminAdsConfigPatchBody, onUpdated: (RemoteAdConfig) -> Unit) {
        viewModelScope.launch {
            moderationRepo.updateRemoteAdsConfig(patch).onSuccess { updated ->
                _adsConfig.value = updated
                onUpdated(updated)
            }.onFailure { err ->
                _errorMessage.value = err.message
            }
        }
    }
}
