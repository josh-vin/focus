package io.jvinnce.focus.ui

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import io.jvinnce.focus.MainActivity
import io.jvinnce.focus.R
import io.jvinnce.focus.core.AppCatalog
import io.jvinnce.focus.core.AppEntry
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.core.Phase
import io.jvinnce.focus.core.SystemPackages
import io.jvinnce.focus.data.Constants
import io.jvinnce.focus.data.Prefs
import io.jvinnce.focus.databinding.FragmentHomeBinding
import io.jvinnce.focus.guard.FocusAccessibilityService
import io.jvinnce.focus.guard.FocusDeviceAdmin
import io.jvinnce.focus.health.Requirement
import io.jvinnce.focus.helper.calendarIntent
import io.jvinnce.focus.helper.clockIntent
import io.jvinnce.focus.helper.expandNotificationDrawer
import io.jvinnce.focus.helper.hideStatusBar
import io.jvinnce.focus.helper.showStatusBar
import io.jvinnce.focus.helper.showToast
import io.jvinnce.focus.helper.targetPackage
import io.jvinnce.focus.listener.OnSwipeTouchListener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The home screen: time, date and the allowed apps as text, over the user's wallpaper. */
class HomeFragment : BaseFragment() {

    private lateinit var prefs: Prefs
    private lateinit var state: FocusState
    private lateinit var catalog: AppCatalog
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val refresh = object : Runnable {
        override fun run() {
            populateNotice()
            binding.root.postDelayed(this, 30_000)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        state = FocusState.get(requireContext())
        catalog = AppCatalog(requireContext())
        binding.homeScroll.setOnTouchListener(gestures(requireContext()))
        binding.clock.setOnClickListener { openIfAllowed(clockIntent()) }
        binding.date.setOnClickListener { openIfAllowed(calendarIntent()) }
    }

    override fun onResume() {
        super.onResume()
        populateDateTime()
        populateApps()
        refresh.run()
        if (prefs.showStatusBar) requireActivity().window.showStatusBar() else requireActivity().window.hideStatusBar()
    }

    override fun onPause() {
        binding.root.removeCallbacks(refresh)
        super.onPause()
    }

    private fun populateDateTime() {
        binding.dateTimeLayout.gravity = prefs.homeAlignment
        binding.dateTimeLayout.isVisible = prefs.dateTimeVisibility != Constants.DateTime.OFF
        binding.clock.isVisible = Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
        binding.date.isVisible = Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)

        var dateText = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date())
        if (!prefs.showStatusBar) {
            val battery = (requireContext().getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (battery > 0) dateText = getString(R.string.day_battery, dateText, battery)
        }
        binding.date.text = dateText.replace(".,", ",")
    }

    private fun populateApps() {
        val list = binding.homeAppsLayout
        list.gravity = prefs.homeAlignment or
                if (prefs.homeBottomAlignment) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
        list.removeAllViews()
        for (app in catalog.homeApps(state.allowedApps, prefs)) {
            val view = layoutInflater.inflate(R.layout.home_app, list, false) as TextView
            view.text = app.label
            view.setOnClickListener { catalog.launch(app.packageName) }
            view.setOnLongClickListener { showMenu(view, app) }
            list.addView(view)
        }
    }

    private fun showMenu(view: View, app: AppEntry): Boolean {
        AllowedAppMenu(requireContext(), state, prefs) { populateApps() }.show(view, app)
        return true
    }

    /** One line at the bottom for anything out of the ordinary. */
    private fun populateNotice() {
        val context = context ?: return
        val pass = state.pass
        val pause = state.pause
        val (text, screen) = when {
            state.phase == Phase.SETUP -> "Finish setting up Focus" to ::SetupFragment
            state.phase == Phase.OFF -> "Focus is off. Turn it back on" to ::SetupFragment
            Requirement.entries.any { it.required && !it.isMet(context) } ->
                "Focus needs attention" to ::StatusFragment

            pause != null -> "Blocking paused, ${minutesLeft(pause.remaining(state.clock))}" to null
            pass != null ->
                "${catalog.label(pass.packageName)} unlocked, ${minutesLeft(pass.deadline.remaining(state.clock))}" to null

            state.allowedApps.isEmpty() -> "Hold an empty spot to open Focus settings" to null
            else -> "" to null
        }
        binding.notice.text = text
        binding.notice.isVisible = text.isNotEmpty()
        binding.notice.setOnClickListener {
            when {
                screen != null -> openScreen(screen())
                pass != null && pause == null -> catalog.launch(pass.packageName)
            }
        }
    }

    private fun minutesLeft(ms: Long) = "${(ms + 59_999) / 60_000} min left"

    /** The clock and date open their apps only when those are on the list. */
    private fun openIfAllowed(intent: Intent) {
        val context = requireContext()
        val target = intent.targetPackage(context) ?: return
        val allowed = !state.isBlocking || state.isAppApproved(target) || SystemPackages(context).isAlwaysAllowed(target)
        if (allowed) runCatching { startActivity(intent) } else context.showToast(R.string.not_on_your_list)
    }

    private fun openScreen(screen: Screen) = (requireActivity() as MainActivity).open(screen)

    private fun lockScreen() {
        val context = context ?: return
        val service = FocusAccessibilityService.instance
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && service != null)
            service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        else
            runCatching { FocusDeviceAdmin.lockNow(context) }
    }

    private fun gestures(context: Context) = object : OnSwipeTouchListener(context) {
        // Watch the gesture but let the ScrollView handle it as well
        override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
            super.onTouch(view, motionEvent)
            return false
        }

        override fun onSwipeDown() {
            if (_binding?.homeScroll?.canScrollVertically(-1) == false) expandNotificationDrawer(context)
        }

        override fun onLongClick() {
            if (isResumed) openScreen(SettingsFragment())
        }

        override fun onDoubleClick() {
            if (prefs.doubleTapToLock) lockScreen()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
