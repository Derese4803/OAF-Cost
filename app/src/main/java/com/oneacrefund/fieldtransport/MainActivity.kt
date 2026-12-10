package com.oneacrefund.fieldtransport

import android.Manifest
import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    companion object {
        private const val SCRIPT_URL = "https://script.google.com/a/macros/oneacrefund.org/s/AKfycby-dswQQz2azbrev6ka39ZalQIkTHSsQQ4wAdR-Tlx6IBB9_9fDuwibamZoHBkhJ3OiTA/exec"
        private const val REQ_PICK_RECEIPTS = 2001
        private const val REQ_LOCATION_PERM = 2002
        private const val MAX_RECEIPT_FILES = 10

        private const val PREFS_NAME = "oaf_field_transport_prefs"
        private const val KEY_OFFLINE_QUEUE = "offline_submission_queue"
        private const val KEY_REG_NAME = "registered_staff_name"
        private const val KEY_REG_PHONE = "registered_staff_phone"
        private const val KEY_REG_CLUSTER = "registered_staff_cluster"
        private const val KEY_REG_EMAIL = "registered_staff_email"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val receiptPhotosBase64 = mutableListOf<String>()
    private var latestGpsLocation: Location? = null
    private val isSyncingQueue = AtomicBoolean(false)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    // Top-level sections
    private lateinit var registrationContainer: LinearLayout
    private lateinit var formContainer: LinearLayout

    // Registration UI
    private lateinit var regNameInput: EditText
    private lateinit var regPhoneInput: EditText
    private lateinit var regClusterInput: EditText
    private lateinit var regEmailInput: EditText

    // Form UI
    private lateinit var registeredStaffBanner: TextView
    private lateinit var syncStatusBanner: TextView
    private lateinit var gpsStatusBadge: TextView
    private lateinit var emailInput: EditText
    private lateinit var fullNameInput: EditText
    private lateinit var phoneInput: EditText
    private lateinit var clusterInput: EditText
    private lateinit var woredaInput: EditText
    private lateinit var kebeleInput: EditText
    private lateinit var costInput: EditText
    private lateinit var transportModeGroup: RadioGroup
    private lateinit var receiptPreviewStrip: LinearLayout
    private lateinit var receiptCountLabel: TextView
    private lateinit var visitReasonGroup: RadioGroup
    private lateinit var visitReasonOtherInput: EditText
    private lateinit var roadConditionGroup: RadioGroup
    private lateinit var delayGroup: RadioGroup
    private lateinit var visitDateInput: EditText
    private lateinit var startTimeInput: EditText
    private lateinit var endTimeInput: EditText
    private lateinit var commentsInput: EditText
    private lateinit var submitBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F0EBF8"))
        }

        val rootWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(28))
        }
        rootScroll.addView(rootWrapper)

        // ==================== 1. FIRST-TIME PHONE REGISTRATION SCREEN ====================
        registrationContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val regHeader = makeFormCard(topAccentHex = "#673AB7").apply {
            addView(TextView(this@MainActivity).apply {
                text = "OAF Field Team Transportation Cost"
                textSize = 21f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#202124"))
            })
            addView(TextView(this@MainActivity).apply {
                text = "Step 1: Register your phone and staff details first so every transport report identifies who submitted it."
                textSize = 13f
                setTextColor(Color.parseColor("#5F6368"))
                setPadding(0, dp(6), 0, dp(4))
            })
            addView(TextView(this@MainActivity).apply {
                text = "* Indicates required question"
                textSize = 12f
                setTextColor(Color.parseColor("#D93025"))
            })
        }
        registrationContainer.addView(regHeader)

        regNameInput = styledInput("Enter your full name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        registrationContainer.addView(questionCard("Staff Full Name", required = true, content = regNameInput))

        regPhoneInput = styledInput("Enter your phone number (e.g., 0911...)", InputType.TYPE_CLASS_PHONE)
        registrationContainer.addView(questionCard("Staff Phone Number", required = true, content = regPhoneInput))

        regClusterInput = styledInput("Enter your assigned Cluster name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        registrationContainer.addView(questionCard("Assigned Cluster Name", required = true, content = regClusterInput))

        regEmailInput = styledInput("Staff Email (optional - leave blank if not needed)", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        registrationContainer.addView(questionCard("Email Address (Optional)", required = false, content = regEmailInput))

        val registerBtn = Button(this).apply {
            text = "Register Phone & Continue →"
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 15f
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#673AB7"))
                cornerRadius = dp(6).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                setMargins(0, dp(6), 0, dp(16))
            }
            setOnClickListener { handleStaffRegistration() }
        }
        registrationContainer.addView(registerBtn)
        rootWrapper.addView(registrationContainer)

        // ==================== 2. TRANSPORTATION COST FORM SCREEN ====================
        formContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val headerCard = makeFormCard(topAccentHex = "#673AB7").apply {
            addView(TextView(this@MainActivity).apply {
                text = "OAF Field Team Transportation Cost"
                textSize = 21f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#202124"))
            })

            // Registered sender badge + Switch User button
            val senderRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#EDE7F6"))
                    cornerRadius = dp(6).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    setMargins(0, dp(8), 0, dp(6))
                }
            }
            registeredStaffBanner = TextView(this@MainActivity).apply {
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#4527A0"))
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            }
            val switchUserBtn = TextView(this@MainActivity).apply {
                text = "Edit / Switch"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#1A73E8"))
                setPadding(dp(8), dp(4), dp(4), dp(4))
                setOnClickListener { openRegistrationForEdit() }
            }
            senderRow.addView(registeredStaffBanner)
            senderRow.addView(switchUserBtn)
            addView(senderRow)

            // Offline / Auto-Sync Queue Status Banner
            syncStatusBanner = TextView(this@MainActivity).apply {
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    setMargins(0, 0, 0, dp(6))
                }
                setOnClickListener {
                    if (isOnline()) {
                        toast("Syncing queued submissions...")
                        flushOfflineQueue()
                    } else {
                        toast("Offline: Will auto-sync when internet is turned on.")
                    }
                }
            }
            addView(syncStatusBanner)

            // Auto-GPS Status Badge
            gpsStatusBadge = TextView(this@MainActivity).apply {
                text = "GPS: Detecting location..."
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#1B5E20"))
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#E8F5E9"))
                    cornerRadius = dp(6).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    setMargins(0, 0, 0, dp(8))
                }
            }
            addView(gpsStatusBadge)

            // Blank optional email field - user types only when needed
            emailInput = styledInput("Staff Email (optional - type if needed)", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            addView(emailInput)

            addView(TextView(this@MainActivity).apply {
                text = "* Indicates required question"
                textSize = 12f
                setTextColor(Color.parseColor("#D93025"))
                setPadding(0, dp(6), 0, 0)
            })
        }
        formContainer.addView(headerCard)

        // Full Name *
        fullNameInput = styledInput("Your answer", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        formContainer.addView(questionCard("Write your full Name?", required = true, content = fullNameInput))

        // Phone Number *
        phoneInput = styledInput("Your answer (e.g., 0911...)", InputType.TYPE_CLASS_PHONE)
        formContainer.addView(questionCard("Write Your phone Number?", required = true, content = phoneInput))

        // Cluster Name *
        clusterInput = styledInput("Your answer", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        formContainer.addView(questionCard("Write your Cluster Name?", required = true, content = clusterInput))

        // Woreda Name *
        woredaInput = styledInput("Your answer", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        formContainer.addView(questionCard("Write the woreda Name you visited?", required = true, content = woredaInput))

        // Kebele Name *
        kebeleInput = styledInput("Your answer", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        formContainer.addView(questionCard("Write The Kebele Name you visited.", required = true, content = kebeleInput))

        // Round-trip Transport Cost *
        costInput = styledInput("Amount in Birr (e.g., 250)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        formContainer.addView(questionCard("Write the amount of transport cost for round trip?", required = true, content = costInput))

        // Primary Mode of Transportation
        val modes = listOf("Public Bus", "Bajaj/Three-wheeler", "Motorcycle", "Rental Car", "Walking")
        transportModeGroup = buildRadioGroup(modes)
        formContainer.addView(questionCard("What was the primary mode of transportation used for this field visit?", required = false, content = transportModeGroup))

        // Receipt / Ticket Photo Upload * (Up to 10 files)
        val uploadBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        receiptCountLabel = TextView(this).apply {
            text = "Upload up to 10 supported images (0 / 10 selected)"
            textSize = 12f
            setTextColor(Color.parseColor("#5F6368"))
            setPadding(0, 0, 0, dp(8))
        }
        val addFileBtn = Button(this).apply {
            text = "＋ Add Receipt / Ticket Photo"
            isAllCaps = false
            setTextColor(Color.parseColor("#1A73E8"))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.parseColor("#DADCE0"))
            }
            setOnClickListener { pickReceiptImages() }
        }
        receiptPreviewStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        val previewScroll = HorizontalScrollView(this).apply { addView(receiptPreviewStrip) }
        uploadBox.addView(receiptCountLabel)
        uploadBox.addView(addFileBtn)
        uploadBox.addView(previewScroll)
        formContainer.addView(questionCard("Please upload a photo of your transport receipt or ticket.", required = true, content = uploadBox))

        // Primary Reason for Field Visit * (with Other)
        val reasonBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val reasons = listOf(
            "Farmer training",
            "Input distribution",
            "Monitoring and evaluation",
            "Meeting with local authorities",
            "TNO support",
            "Other"
        )
        visitReasonGroup = buildRadioGroup(reasons)
        visitReasonOtherInput = styledInput("Specify other reason...", InputType.TYPE_CLASS_TEXT).apply {
            visibility = View.GONE
        }
        visitReasonGroup.setOnCheckedChangeListener { group, checkedId ->
            val selected = group.findViewById<RadioButton>(checkedId)?.text?.toString()
            visitReasonOtherInput.visibility = if (selected == "Other") View.VISIBLE else View.GONE
        }
        reasonBox.addView(visitReasonGroup)
        reasonBox.addView(visitReasonOtherInput)
        formContainer.addView(questionCard("What was the primary reason for your field visit?", required = true, content = reasonBox))

        // Road Accessibility & Condition (1 = Very Poor .. 5 = Excellent) *
        val scaleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(4))
        }
        val scaleLabelsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(this@MainActivity).apply {
                text = "1 = Very Poor"
                textSize = 12f
                setTextColor(Color.parseColor("#5F6368"))
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
            addView(TextView(this@MainActivity).apply {
                text = "5 = Excellent"
                textSize = 12f
                gravity = Gravity.END
                setTextColor(Color.parseColor("#5F6368"))
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
        }
        roadConditionGroup = RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            for (score in 1..5) {
                addView(RadioButton(this@MainActivity).apply {
                    text = score.toString()
                    setPadding(dp(8), dp(4), dp(14), dp(4))
                })
            }
        }
        scaleContainer.addView(scaleLabelsRow)
        scaleContainer.addView(roadConditionGroup)
        formContainer.addView(questionCard("How would you rate the overall accessibility and condition of the roads in the visited Kebele?", required = true, content = scaleContainer))

        // Transportation Delays
        val delays = listOf("Yes, significant delays", "Yes, minor delays", "No delays")
        delayGroup = buildRadioGroup(delays)
        formContainer.addView(questionCard("Did you encounter any transportation delays during your field visit?", required = false, content = delayGroup))

        // Visit Date *
        visitDateInput = styledInput("Tap to select date (YYYY-MM-DD)", InputType.TYPE_NULL).apply {
            isFocusable = false
            setOnClickListener { showDatePicker(this) }
        }
        formContainer.addView(questionCard("Please select the date when your field visit took place.", required = true, content = visitDateInput))

        // Start & End Time *
        val timeBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startTimeInput = styledInput("Start Time (HH:MM)", InputType.TYPE_NULL).apply {
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(6), 0) }
            setOnClickListener { showTimePicker(this) }
        }
        endTimeInput = styledInput("End Time (HH:MM)", InputType.TYPE_NULL).apply {
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(6), 0, 0, 0) }
            setOnClickListener { showTimePicker(this) }
        }
        timeBox.addView(startTimeInput)
        timeBox.addView(endTimeInput)
        formContainer.addView(questionCard("Please specify the exact time your field visit started and ended.", required = true, content = timeBox))

        // Comments *
        val commentsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        commentsInput = styledInput("Your answer (or tap N/A below)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply {
            minLines = 2
        }
        val naBtn = Button(this).apply {
            text = "Fill \"N/A\""
            isAllCaps = false
            textSize = 12f
            setOnClickListener { commentsInput.setText("N/A") }
        }
        commentsBox.addView(commentsInput)
        commentsBox.addView(naBtn)
        formContainer.addView(questionCard("Any comments you want to share? If don't have any comment you can Put N/A", required = true, content = commentsBox))

        // Submit & Clear Row
   val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(16))
        }
        submitBtn = Button(this).apply {
            text = "Submit"
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#673AB7"))
                cornerRadius = dp(6).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(8), 0) }
            setOnClickListener { validateAndSubmit() }
        }
        val clearBtn = Button(this).apply {
            text = "Clear form"
            setTextColor(Color.parseColor("#673AB7"))
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(6).toFloat()
            }
            setOnClickListener { clearTripFieldsOnly() }
        }
        actionRow.addView(submitBtn)
        actionRow.addView(clearBtn)
        formContainer.addView(actionRow)

        rootWrapper.addView(formContainer)
        setContentView(rootScroll)

        // Show registration screen first if phone is not yet registered
        if (isStaffRegistered()) {
            applyRegisteredStaffToForm()
            registrationContainer.visibility = View.GONE
            formContainer.visibility = View.VISIBLE
        } else {
            registrationContainer.visibility = View.VISIBLE
            formContainer.visibility = View.GONE
        }

        requestAndStartAutoGps()
        registerAutoSyncNetworkListener()
        updateSyncBanner()
        if (isOnline()) {
            flushOfflineQueue()
        }
    }

    override fun onResume() {
        super.onResume()
        updateSyncBanner()
        if (isOnline()) {
            flushOfflineQueue()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            networkCallback?.let { cm.unregisterNetworkCallback(it) }
        } catch (_: Throwable) {
        }
    }
    // ==================== FIRST-TIME STAFF PHONE REGISTRATION ====================
    private fun isStaffRegistered(): Boolean {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val phone = prefs.getString(KEY_REG_PHONE, "").orEmpty()
        val name = prefs.getString(KEY_REG_NAME, "").orEmpty()
        return phone.isNotEmpty() && name.isNotEmpty()
    }

    private fun normalizePhone(raw: String): String {
        val digits = raw.replace(Regex("\\D"), "")
        if (digits.startsWith("251") && digits.length == 12) return "0" + digits.substring(3)
        if (digits.startsWith("9") && digits.length == 9) return "0$digits"
        if (digits.startsWith("7") && digits.length == 9) return "0$digits"
        return digits
    }

    private fun handleStaffRegistration() {
        val name = regNameInput.text.toString().trim()
        val phone = normalizePhone(regPhoneInput.text.toString().trim())
        val cluster = regClusterInput.text.toString().trim()
        val email = regEmailInput.text.toString().trim()

        if (name.isEmpty()) {
            toast("Please enter your full name")
            return
        }
        if (phone.length < 9) {
            toast("Please enter a valid phone number")
            return
        }
        if (cluster.isEmpty()) {
            toast("Please enter your assigned Cluster name")
            return
        }

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_REG_NAME, name)
            .putString(KEY_REG_PHONE, phone)
            .putString(KEY_REG_CLUSTER, cluster)
            .putString(KEY_REG_EMAIL, email)
            .commit()

        // Queue a staff registration event so Google Sheet logs the registered user too
        val regPayload = JSONObject().apply {
            put("submission_id", "REG_${UUID.randomUUID()}")
            put("action", "register_staff")
            put("full_name", name)
            put("phone", phone)
            put("cluster", cluster)
            put("email", email)
        }
        if (isOnline()) {
            thread {
                val res = postJson(regPayload)
                if (!res.optBoolean("ok")) {
                    enqueueOfflineSubmission(regPayload)
                }
            }
        } else {
            enqueueOfflineSubmission(regPayload)
        }

        applyRegisteredStaffToForm()
        registrationContainer.visibility = View.GONE
        formContainer.visibility = View.VISIBLE
        toast("Registered: $name ($phone)")
    }

    private fun openRegistrationForEdit() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        regNameInput.setText(prefs.getString(KEY_REG_NAME, ""))
        regPhoneInput.setText(prefs.getString(KEY_REG_PHONE, ""))
        regClusterInput.setText(prefs.getString(KEY_REG_CLUSTER, ""))
        regEmailInput.setText(prefs.getString(KEY_REG_EMAIL, ""))
        formContainer.visibility = View.GONE
        registrationContainer.visibility = View.VISIBLE
    }

    private fun applyRegisteredStaffToForm() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val regName = prefs.getString(KEY_REG_NAME, "").orEmpty()
        val regPhone = prefs.getString(KEY_REG_PHONE, "").orEmpty()
        val regCluster = prefs.getString(KEY_REG_CLUSTER, "").orEmpty()
        val regEmail = prefs.getString(KEY_REG_EMAIL, "").orEmpty()

        registeredStaffBanner.text = "Sender: $regName ($regPhone)"
        fullNameInput.setText(regName)
        phoneInput.setText(regPhone)
        clusterInput.setText(regCluster)
        emailInput.setText(regEmail)
    }

    // ==================== AUTO-SYNC WHEN INTERNET OPENS ====================
    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun registerAutoSyncNetworkListener() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handler.post {
                        updateSyncBanner()
                        flushOfflineQueue()
                    }
                }

                override fun onLost(network: Network) {
                    handler.post { updateSyncBanner() }
                }
            }
            networkCallback = cb
            cm.registerNetworkCallback(req, cb)
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    private fun getOfflineQueue(): JSONArray {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_OFFLINE_QUEUE, "[]") ?: "[]"
        return try {
            JSONArray(raw)
        } catch (_: Throwable) {
            JSONArray()
        }
    }

    @Synchronized
    private fun saveOfflineQueue(arr: JSONArray) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_OFFLINE_QUEUE, arr.toString()).commit()
    }

    @Synchronized
    private fun enqueueOfflineSubmission(payload: JSONObject) {
        val queue = getOfflineQueue()
        queue.put(payload)
        saveOfflineQueue(queue)
        handler.post { updateSyncBanner() }
    }

    private fun updateSyncBanner() {
        val count = getOfflineQueue().length()
        val online = isOnline()
        when {
            count > 0 && online -> {
                syncStatusBanner.text = "Syncing $count queued item(s)..."
                syncStatusBanner.setTextColor(Color.parseColor("#0D47A1"))
                syncStatusBanner.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#E3F2FD"))
                    cornerRadius = dp(6).toFloat()
                }
            }
            count > 0 && !online -> {
                syncStatusBanner.text = "Offline: $count item(s) saved locally — will auto-sync when internet opens"
                syncStatusBanner.setTextColor(Color.parseColor("#E65100"))
                syncStatusBanner.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FFF3E0"))
                    cornerRadius = dp(6).toFloat()
                }
            }
            online -> {
                syncStatusBanner.text = "Online • Auto-Sync Ready"
                syncStatusBanner.setTextColor(Color.parseColor("#1B5E20"))
                syncStatusBanner.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#E8F5E9"))
                    cornerRadius = dp(6).toFloat()
                }
            }
            else -> {
                syncStatusBanner.text = "Offline Mode • Forms will save locally & auto-sync when internet opens"
                syncStatusBanner.setTextColor(Color.parseColor("#455A64"))
                syncStatusBanner.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#ECEFF1"))
                    cornerRadius = dp(6).toFloat()
                }
            }
        }
    }

    private fun flushOfflineQueue() {
        if (!isOnline()) {
            updateSyncBanner()
            return
        }
        if (getOfflineQueue().length() == 0) {
            updateSyncBanner()
            return
        }
        if (!isSyncingQueue.compareAndSet(false, true)) return

        thread {
            try {
                var syncedCount = 0
                while (isOnline()) {
                    val queue = getOfflineQueue()
                    if (queue.length() == 0) break

                    val firstItem = queue.getJSONObject(0)
                    val res = postJson(firstItem)
                    if (res.optBoolean("ok")) {
                        val remaining = JSONArray()
                        for (i in 1 until queue.length()) {
                            remaining.put(queue.getJSONObject(i))
                        }
                        saveOfflineQueue(remaining)
                        syncedCount++
                        handler.post { updateSyncBanner() }
                    } else {
                        break
                    }
                }
                if (syncedCount > 0) {
                    handler.post {
                        toast("Auto-synced $syncedCount offline item(s)!")
                        updateSyncBanner()
                    }
                }
            } finally {
                isSyncingQueue.set(false)
                handler.post { updateSyncBanner() }
            }
        }
    }

    // ==================== AUTO GPS CAPTURE (NO SMS / NO CALLS) ====================
    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestAndStartAutoGps() {
        if (!hasLocationPermission()) {
            gpsStatusBadge.text = "GPS: Permission needed to tag visit location"
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQ_LOCATION_PERM
            )
            return
        }
        startGpsUpdates()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION_PERM) {
            if (hasLocationPermission()) {
                startGpsUpdates()
            } else {
                gpsStatusBadge.text = "GPS: Location permission denied"
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGpsUpdates() {
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val cached = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (cached != null) {
                updateGpsDisplay(cached)
            }

            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    updateGpsDisplay(location)
                }
            }

            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5000L, 5f, listener)
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 10f, listener)
            }
        } catch (_: Throwable) {
            gpsStatusBadge.text = "GPS: Unavailable on device"
        }
    }

    private fun updateGpsDisplay(loc: Location) {
        latestGpsLocation = loc
        gpsStatusBadge.text = String.format(
            Locale.US,
            "GPS Ready: %.5f, %.5f (±%.0fm)",
            loc.latitude,
            loc.longitude,
            loc.accuracy
        )
    }

    // ==================== VALIDATION & SUBMISSION ====================
    private fun validateAndSubmit() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val registeredPhone = prefs.getString(KEY_REG_PHONE, "").orEmpty()
        val registeredName = prefs.getString(KEY_REG_NAME, "").orEmpty()
        val registeredCluster = prefs.getString(KEY_REG_CLUSTER, "").orEmpty()

        val email = emailInput.text.toString().trim()
        val fullName = fullNameInput.text.toString().trim()
        val phone = normalizePhone(phoneInput.text.toString().trim())
        val cluster = clusterInput.text.toString().trim()
        val woreda = woredaInput.text.toString().trim()
        val kebele = kebeleInput.text.toString().trim()
        val cost = costInput.text.toString().trim()
        val transportMode = selectedRadioText(transportModeGroup)
        val rawReason = selectedRadioText(visitReasonGroup)
        val reason = if (rawReason == "Other") "Other: ${visitReasonOtherInput.text.toString().trim()}" else rawReason
        val roadScore = selectedRadioText(roadConditionGroup)
        val delays = selectedRadioText(delayGroup)
        val visitDate = visitDateInput.text.toString().trim()
        val startTime = startTimeInput.text.toString().trim()
        val endTime = endTimeInput.text.toString().trim()
        val comments = commentsInput.text.toString().trim()

        if (fullName.isEmpty() || phone.isEmpty() || cluster.isEmpty() || woreda.isEmpty() || kebele.isEmpty() || cost.isEmpty()) {
            toast("Please fill in all required text fields (*)")
            return
        }
        if (receiptPhotosBase64.isEmpty()) {
            toast("Please upload at least 1 receipt or ticket photo (*)")
            return
        }
        if (rawReason.isEmpty() || (rawReason == "Other" && visitReasonOtherInput.text.toString().trim().isEmpty())) {
            toast("Please select the primary reason for your field visit (*)")
            return
        }
        if (roadScore.isEmpty()) {
            toast("Please rate road accessibility and condition (1-5) (*)")
            return
        }
        if (visitDate.isEmpty() || startTime.isEmpty() || endTime.isEmpty()) {
            toast("Please select the visit date, start time, and end time (*)")
            return
        }
        if (comments.isEmpty()) {
            toast("Please enter comments or tap \"N/A\" (*)")
            return
        }

        if (latestGpsLocation == null && hasLocationPermission()) {
            try {
                val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                @SuppressLint("MissingPermission")
                latestGpsLocation = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            } catch (_: Throwable) {
            }
        }

        val gpsLat = latestGpsLocation?.latitude ?: 0.0
        val gpsLon = latestGpsLocation?.longitude ?: 0.0
        val gpsAcc = latestGpsLocation?.accuracy ?: -1f
        val mapsUrl = if (latestGpsLocation != null) "https://maps.google.com/?q=$gpsLat,$gpsLon" else ""

        val payload = JSONObject().apply {
            put("submission_id", UUID.randomUUID().toString())
            put("action", "submit_transport_cost")
            put("registered_phone", registeredPhone)
            put("registered_name", registeredName)
            put("registered_cluster", registeredCluster)
            put("email", email)
            put("full_name", fullName)
            put("phone", phone)
            put("cluster", cluster)
            put("woreda", woreda)
            put("kebele", kebele)
            put("transport_cost_birr", cost)
            put("transport_mode", transportMode)
            put("receipt_photos", JSONArray(receiptPhotosBase64))
            put("visit_reason", reason)
            put("road_condition_rating", roadScore)
            put("delays", delays)
            put("visit_date", visitDate)
            put("start_time", startTime)
            put("end_time", endTime)
            put("comments", comments)
            put("gps_lat", gpsLat)
            put("gps_lon", gpsLon)
            put("gps_accuracy_m", gpsAcc)
            put("gps_map_url", mapsUrl)
        }

        if (!isOnline()) {
            enqueueOfflineSubmission(payload)
            toast("Saved offline! Will auto-sync when internet is turned on.")
            clearTripFieldsOnly()
            return
        }

        submitBtn.isEnabled = false
        submitBtn.text = "Submitting..."

        thread {
            val res = postJson(payload)
            handler.post {
                submitBtn.isEnabled = true
                submitBtn.text = "Submit"
                if (res.optBoolean("ok")) {
                    toast("Response recorded successfully!")
                    clearTripFieldsOnly()
                    flushOfflineQueue()
                } else {
                    enqueueOfflineSubmission(payload)
                    toast("Network weak — saved locally and will auto-sync automatically.")
                    clearTripFieldsOnly()
                }
            }
        }
    }

    private fun clearTripFieldsOnly() {
        // Keep registered staff name, phone, cluster, and email pre-filled for next trip
        woredaInput.setText("")
        kebeleInput.setText("")
        costInput.setText("")
        transportModeGroup.clearCheck()
        receiptPhotosBase64.clear()
        renderReceiptPreviews()
        visitReasonGroup.clearCheck()
        visitReasonOtherInput.setText("")
        visitReasonOtherInput.visibility = View.GONE
        roadConditionGroup.clearCheck()
        delayGroup.clearCheck()
        visitDateInput.setText("")
        startTimeInput.setText("")
        endTimeInput.setText("")
        commentsInput.setText("")
    }

    private fun pickReceiptImages() {
        if (receiptPhotosBase64.size >= MAX_RECEIPT_FILES) {
            toast("Maximum $MAX_RECEIPT_FILES photos allowed")
            return
        }
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(Intent.createChooser(intent, "Select Receipt Photos"), REQ_PICK_RECEIPTS)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_RECEIPTS || resultCode != RESULT_OK || data == null) return

        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                if (receiptPhotosBase64.size >= MAX_RECEIPT_FILES) break
                encodeUriToBase64(clip.getItemAt(i).uri)?.let { receiptPhotosBase64.add(it) }
            }
        } else {
            data.data?.let { uri ->
                if (receiptPhotosBase64.size < MAX_RECEIPT_FILES) {
                    encodeUriToBase64(uri)?.let { receiptPhotosBase64.add(it) }
                }
            }
        }
        renderReceiptPreviews()
    }

    private fun renderReceiptPreviews() {
        receiptPreviewStrip.removeAllViews()
        receiptCountLabel.text = "Upload up to 10 supported images (${receiptPhotosBase64.size} / 10 selected)"
        for ((index, b64) in receiptPhotosBase64.withIndex()) {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val thumbWrap = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, 0, dp(8), 0)
            }
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bmp)
            }
            val removeTxt = TextView(this).apply {
                text = "✕ Remove"
                textSize = 11f
                setTextColor(Color.parseColor("#D93025"))
                setPadding(0, dp(4), 0, 0)
                setOnClickListener {
                    receiptPhotosBase64.removeAt(index)
                    renderReceiptPreviews()
                }
            }
            thumbWrap.addView(iv)
            thumbWrap.addView(removeTxt)
            receiptPreviewStrip.addView(thumbWrap)
        }
    }

    private fun encodeUriToBase64(uri: Uri): String? {
        return try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val orig = BitmapFactory.decodeStream(stream) ?: return null
                val maxDim = 720
                val scale = minOf(maxDim.toFloat() / orig.width, maxDim.toFloat() / orig.height, 1.0f)
                val scaled = Bitmap.createScaledBitmap(
                    orig,
                    (orig.width * scale).toInt().coerceAtLeast(1),
                    (orig.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                val baos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 65, baos)
                Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun postJson(payload: JSONObject): JSONObject {
        return try {
            val conn = (URL(SCRIPT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 25000
                readTimeout = 25000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader()?.use { it.readText() }?.trim().orEmpty()
            if (text.startsWith("{")) JSONObject(text)
            else JSONObject().apply { put("ok", false); put("error", "Non-JSON server response (HTTP $code)") }
        } catch (e: Throwable) {
            JSONObject().apply { put("ok", false); put("error", e.message ?: "Network error") }
        }
    }

    private fun showDatePicker(target: EditText) {
        val cal = Calendar.getInstance()
        DatePickerDialog(this, { _, y, m, d ->
            target.setText(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d))
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun showTimePicker(target: EditText) {
        val cal = Calendar.getInstance()
        TimePickerDialog(this, { _, hr, min ->
            target.setText(String.format(Locale.US, "%02d:%02d", hr, min))
        }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
    }

    private fun selectedRadioText(group: RadioGroup): String {
        val id = group.checkedRadioButtonId
        if (id == -1) return ""
        return group.findViewById<RadioButton>(id)?.text?.toString().orEmpty()
    }

    private fun buildRadioGroup(options: List<String>): RadioGroup {
        return RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            for (opt in options) {
                addView(RadioButton(this@MainActivity).apply {
                    text = opt
                    textSize = 14f
                    setTextColor(Color.parseColor("#202124"))
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                })
            }
        }
    }

    private fun questionCard(title: String, required: Boolean, content: View): LinearLayout {
        return makeFormCard().apply {
            val label = SpannableStringBuilder(title)
            if (required) {
                val start = label.length
                label.append(" *")
                label.setSpan(ForegroundColorSpan(Color.parseColor("#D93025")), start, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#202124"))
                setPadding(0, 0, 0, dp(10))
            })
            addView(content)
        }
    }

    private fun makeFormCard(topAccentHex: String? = null): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(topAccentHex?.let { 2 } ?: 1), Color.parseColor(topAccentHex ?: "#DADCE0"))
            }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                setMargins(0, 0, 0, dp(12))
            }
        }
    }

    private fun styledInput(hintText: String, type: Int): EditText {
        return EditText(this).apply {
            hint = hintText
            inputType = type
            textSize = 14f
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FAFAFA"))
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.parseColor("#DADCE0"))
            }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
