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
import com.example.data.repository.*
import com.example.domain.model.*
import com.example.domain.repositories.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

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
    private val authRepo: AuthRepository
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
                    AssistanceStatus.ASSISTANCE_IN_PROGRESS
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
    }

    fun onStateSelected(s: String?) {
        _filterCriteria.value = _filterCriteria.value.copy(state = s)
    }

    fun onCitySelected(c: String?) {
        _filterCriteria.value = _filterCriteria.value.copy(city = c)
    }

    fun toggleUrgent() {
        _filterCriteria.value = _filterCriteria.value.copy(onlyUrgent = !_filterCriteria.value.onlyUrgent)
    }

    fun onUrgencyTierSelected(tier: UrgencyTier?) {
        val current = _filterCriteria.value.urgencyTier
        _filterCriteria.value = _filterCriteria.value.copy(urgencyTier = if (current == tier) null else tier)
    }

    fun onVerificationStatusSelected(v: VerificationStatus?) {
        _filterCriteria.value = _filterCriteria.value.copy(verificationStatus = v)
    }

    fun clearFilters() {
        _filterCriteria.value = FilterCriteria()
        refresh()
    }
}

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

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _loadedImages = MutableStateFlow<List<RequestImageMeta>>(emptyList())
    val loadedImages: StateFlow<List<RequestImageMeta>> = _loadedImages.asStateFlow()

    private val _offerHelpResult = MutableStateFlow<String?>(null)
    val offerHelpResult = _offerHelpResult.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting = _isSubmitting.asStateFlow()

    private val _boostEligibility = MutableStateFlow<BoostEligibility?>(null)
    val boostEligibility: StateFlow<BoostEligibility?> = _boostEligibility.asStateFlow()

    init {
        refreshRequest()
    }

    fun refreshRequest() {
        viewModelScope.launch {
            _isLoading.value = true
            _loadError.value = null
            val res = assistanceRepo.fetchRequestByIdResult(requestId)
            res.onSuccess { fresh ->
                if (fresh.images.isNotEmpty()) {
                    _loadedImages.value = fresh.images
                }
            }.onFailure { err ->
                _loadError.value = err.message ?: "Unable to load assistance request right now."
            }
            assistanceRepo.checkBoostEligibility(requestId).onSuccess {
                _boostEligibility.value = it
            }
            _isLoading.value = false
        }
    }

    fun uploadAdditionalImages(images: List<PreparedDocument>) {
        if (images.isEmpty()) return
        viewModelScope.launch {
            _isSubmitting.value = true
            _errorMessage.value = null
            val res = assistanceRepo.uploadImages(requestId, images)
            res.onSuccess { uploaded ->
                _loadedImages.value = (_loadedImages.value + uploaded).distinctBy { it.id }
                _offerHelpResult.value =
                    "${uploaded.size} bill image(s) uploaded privately. Your request is queued for moderation review."
                refreshRequest()
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "Could not upload bill images."
            }
            _isSubmitting.value = false
        }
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
                        "Your offer to help has been sent to ${currentReq.beneficiaryDisplayName}. Once accepted, their chosen contact channel will be shared with you."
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

    fun closeOwnRequest(withdraw: Boolean = false) {
        viewModelScope.launch {
            _isSubmitting.value = true
            val status = if (withdraw) AssistanceStatus.WITHDRAWN else AssistanceStatus.CLOSED
            val res = assistanceRepo.updateRequestStatus(requestId, status)
            res.onSuccess {
                _offerHelpResult.value = if (withdraw) "Request withdrawn." else "Request marked as closed."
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
            val res = moderationRepo.submitReport(
                reporterId = prefs.currentUserId,
                reportedUserId = currentReq.beneficiaryId,
                requestId = currentReq.id,
                category = category,
                description = description
            )
            res.onSuccess {
                _offerHelpResult.value = "Thank you. Your safety report has been submitted for moderator review."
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
    val institutionName = MutableStateFlow("")
    val billReference = MutableStateFlow("")
    val billAmount = MutableStateFlow("")
    val outstandingAmount = MutableStateFlow("")
    val dueDateDays = MutableStateFlow("7")
    val city = MutableStateFlow("")
    val state = MutableStateFlow("")
    val description = MutableStateFlow("")

    // Real user-selected bill images prepared via zero-permission Android Photo Picker (max 7 images, JPEG/PNG/WebP, <= 5 MB each)
    val selectedImages = MutableStateFlow<List<PreparedDocument>>(emptyList())
    val publicProfileMode = MutableStateFlow(PublicVisibility.FIRST_NAME_ONLY)
    val confirmationChecked = MutableStateFlow(false)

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

    fun addPreparedImages(newImages: List<PreparedDocument>) {
        if (newImages.isEmpty()) return
        val current = selectedImages.value
        val remainingSlots = DocumentUploadHelper.MAX_IMAGES_PER_REQUEST - current.size
        if (remainingSlots <= 0) {
            formError.value = "You can attach at most ${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST} bill images per request."
            return
        }
        val accepted = newImages.take(remainingSlots)
        selectedImages.value = current + accepted
        formError.value = if (newImages.size > remainingSlots) {
            "Maximum ${DocumentUploadHelper.MAX_IMAGES_PER_REQUEST} bill images allowed. Only the first $remainingSlots image(s) were added."
        } else {
            null
        }
    }

    fun removePreparedImage(index: Int) {
        val current = selectedImages.value
        if (index in current.indices) {
            selectedImages.value = current.toMutableList().apply { removeAt(index) }
            formError.value = null
        }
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
            try {
                val prefs = userPrefsRepo.userPreferences.first()
                val user = userRepo.getUserById(prefs.currentUserId)
                if (user == null) {
                    formError.value = "Please sign in before submitting an assistance request."
                    return@launch
                }

                val bill = billAmount.value.toDoubleOrNull() ?: 0.0
                val outstanding = outstandingAmount.value.toDoubleOrNull() ?: bill
                val days = dueDateDays.value.toLongOrNull() ?: 7L
                val dueDateMs = System.currentTimeMillis() + (days * 86_400_000L)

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
                    description = description.value.trim(),
                    city = city.value.trim(),
                    state = state.value.trim(),
                    publicVisibility = publicProfileMode.value
                )

                val createRes = assistanceRepo.createRequestWithIdempotency(req, submissionIdempotencyKey)
                val newId = createRes.getOrElse { err ->
                    formError.value = err.message ?: "Could not submit assistance request."
                    return@launch
                }

                // Upload private supporting bill images if attached (max 7 JPEG/PNG/WebP images)
                val images = selectedImages.value
                if (images.isNotEmpty()) {
                    val uploadRes = assistanceRepo.uploadImages(newId, images)
                    if (uploadRes.isFailure) {
                        formError.value =
                            "Request submitted for review, but image upload failed: ${uploadRes.exceptionOrNull()?.message}. You can attach images from My Requests."
                    }
                }

                createdRequestId.value = newId
                // Check server-side eligibility (will only become eligible after moderator approval)
                assistanceRepo.checkBoostEligibility(newId).onSuccess { eligibility ->
                    if (eligibility.eligible) {
                        boostEligibilityAfterSubmit.value = eligibility
                    }
                }

                currentStep.value = 6
                isSubmitted.value = true
            } finally {
                isSubmitting.value = false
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
            if (r1.isFailure && r2.isFailure && r3.isFailure && r4.isFailure) {
                _refreshError.value = r1.exceptionOrNull()?.message
                    ?: "Cannot reach Shyaam server right now. Showing last cached data."
            }
            _isRefreshing.value = false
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
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun cancelContactRequest(requestId: String) {
        viewModelScope.launch {
            contactRepo.cancelContactRequest(requestId)
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun revokeConsent(contactRequestId: String) {
        viewModelScope.launch {
            contactRepo.revokeConsent(contactRequestId)
                .onSuccess { _statusMessage.value = "Contact consent revoked." }
                .onFailure { _statusMessage.value = it.message }
        }
    }

    fun reportAssistance(
        assistanceRequestId: String,
        amount: Double,
        evidence: String?
    ) {
        viewModelScope.launch {
            val prefs = preferences.value
            val req = assistanceRepo.getRequestById(assistanceRequestId) ?: return@launch
            assistanceRecordRepo.reportAssistanceProvided(
                assistanceRequestId = assistanceRequestId,
                donorId = prefs.currentUserId,
                donorName = "",
                beneficiaryId = req.beneficiaryId,
                amount = amount,
                evidenceReference = evidence
            ).onSuccess {
                _statusMessage.value = "Assistance reported. Waiting for beneficiary confirmation."
            }.onFailure {
                _statusMessage.value = it.message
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
            }.onFailure {
                _statusMessage.value = it.message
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
                fullName = fullName.trim(),
                displayName = displayName.trim(),
                mobileNumber = mobile.trim(),
                city = city.trim(),
                state = state.trim()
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

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    init {
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            moderationRepo.fetchAdminOverview()
                .onSuccess { _metrics.value = it }
                .onFailure { _errorMessage.value = it.message ?: "Administrator access required." }
            moderationRepo.fetchAdminUsers().onSuccess { _users.value = it }
            moderationRepo.fetchAdminRequests().onSuccess { _requests.value = it }
            moderationRepo.fetchAdminReports().onSuccess { _reports.value = it }
            moderationRepo.fetchAdminAuditLogs().onSuccess { _auditEvents.value = it }
            authRepo.fetchRemoteAdConfig().onSuccess { _adsConfig.value = it }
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

    fun loadPrivateImage(requestId: String, imageId: String, onResult: (Result<ByteArray>) -> Unit) {
        viewModelScope.launch {
            onResult(assistanceRepo.downloadPrivateImage(requestId, imageId))
        }
    }

    fun setUserStatus(userId: String, status: AccountStatus) {
        viewModelScope.launch {
            userRepo.updateUserStatus(userId, status)
            refreshAll()
        }
    }

    fun resolveReport(reportId: String, status: String) {
        viewModelScope.launch {
            moderationRepo.updateReportStatus(reportId, status)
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
