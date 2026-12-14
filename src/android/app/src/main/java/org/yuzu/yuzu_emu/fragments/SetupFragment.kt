// SPDX-FileCopyrightText: Copyright 2026 Eden Emulator Project
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.fragments

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.navigation.findNavController
import androidx.preference.PreferenceManager
import com.google.android.material.color.MaterialColors
import com.google.android.material.transition.MaterialFadeThrough
import java.io.File
import org.yuzu.yuzu_emu.NativeLibrary
import org.yuzu.yuzu_emu.R
import org.yuzu.yuzu_emu.YuzuApplication
import org.yuzu.yuzu_emu.databinding.FragmentSetupBinding
import org.yuzu.yuzu_emu.databinding.ItemSetupStepBinding
import org.yuzu.yuzu_emu.features.settings.model.Settings
import org.yuzu.yuzu_emu.model.GamesViewModel
import org.yuzu.yuzu_emu.model.HomeViewModel
import org.yuzu.yuzu_emu.ui.main.MainActivity
import org.yuzu.yuzu_emu.utils.DirectoryInitialization
import org.yuzu.yuzu_emu.utils.LosslessScalingHelper
import org.yuzu.yuzu_emu.utils.NativeConfig
import org.yuzu.yuzu_emu.utils.ViewUtils.setVisible
import org.yuzu.yuzu_emu.utils.collect

/** First-run setup: one screen with a checklist (keys, firmware, games, then optional steps). */
class SetupFragment : Fragment() {
    private var _binding: FragmentSetupBinding? = null
    private val binding get() = _binding!!

    private val homeViewModel: HomeViewModel by activityViewModels()
    private val gamesViewModel: GamesViewModel by activityViewModels()

    private lateinit var mainActivity: MainActivity

    private var hasBeenWarned = false

    // Android 13+ asks for notifications on a page of its own before the checklist.
    private var showingNotificationsPage = false

    private class Step(
        val titleId: Int,
        val hintId: Int,
        val actionId: Int,
        val optional: Boolean,
        val action: () -> Unit,
        val isComplete: () -> Boolean,
        val warningTitleId: Int = 0,
        val warningDescriptionId: Int = 0,
        val warningHelpLinkId: Int = 0
    )

    private val steps: List<Step> by lazy { buildSteps() }

    companion object {
        private const val KEY_HAS_BEEN_WARNED = "HasBeenWarned"
        private const val KEY_NOTIFICATIONS_PAGE = "NotificationsPage"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exitTransition = MaterialFadeThrough()
        hasBeenWarned = savedInstanceState?.getBoolean(KEY_HAS_BEEN_WARNED) ?: false
        showingNotificationsPage = savedInstanceState?.getBoolean(KEY_NOTIFICATIONS_PAGE)
            ?: (canAskForNotifications() && !notificationsEnabled())
    }

    private fun canAskForNotifications() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    private fun notificationsEnabled() =
        NotificationManagerCompat.from(YuzuApplication.appContext).areNotificationsEnabled()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSetupBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        mainActivity = requireActivity() as MainActivity

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!showingNotificationsPage && canAskForNotifications() &&
                        !notificationsEnabled()
                    ) {
                        showPage(notifications = true)
                    } else {
                        requireActivity().finish()
                    }
                }
            }
        )

        requireActivity().window.navigationBarColor =
            ContextCompat.getColor(requireContext(), android.R.color.transparent)

        homeViewModel.gamesDirSelected.collect(
            viewLifecycleOwner,
            resetState = { homeViewModel.setGamesDirSelected(false) }
        ) { if (it) refreshSteps() }

        binding.buttonContinue.setOnClickListener {
            if (showingNotificationsPage) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onContinue()
            }
        }
        binding.buttonSecondary.setOnClickListener { showPage(notifications = false) }
        showPage(showingNotificationsPage)

        // Installs report back through dialogs: refresh the checklist when one closes.
        requireActivity().supportFragmentManager
            .registerFragmentLifecycleCallbacks(dialogWatcher, false)

        refreshSteps()
        setInsets()
    }

    override fun onResume() {
        super.onResume()
        // Permissions and files can change while another app is in front.
        if (_binding != null) {
            refreshSteps()
        }
    }

    override fun onStop() {
        super.onStop()
        NativeConfig.saveGlobalConfig()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_HAS_BEEN_WARNED, hasBeenWarned)
        outState.putBoolean(KEY_NOTIFICATIONS_PAGE, showingNotificationsPage)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        requireActivity().supportFragmentManager.unregisterFragmentLifecycleCallbacks(dialogWatcher)
        _binding = null
    }

    private val dialogWatcher = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
            if (f is DialogFragment) {
                refreshSteps()
            }
        }
    }

    private fun buildSteps(): List<Step> = buildList {
        add(
            Step(
                R.string.install_prod_keys,
                R.string.eggns_setup_keys_hint,
                R.string.eggns_setup_select,
                optional = false,
                action = { getProdKey.launch(arrayOf("*/*")) },
                isComplete = {
                    File(DirectoryInitialization.userDirectory + "/keys/prod.keys").exists() &&
                        NativeLibrary.areKeysPresent()
                },
                warningTitleId = R.string.install_prod_keys_warning,
                warningDescriptionId = R.string.install_prod_keys_warning_description,
                warningHelpLinkId = R.string.install_prod_keys_warning_help
            )
        )
        add(
            Step(
                R.string.install_firmware,
                R.string.eggns_setup_firmware_hint,
                R.string.eggns_setup_select,
                optional = false,
                action = { getFirmware.launch(arrayOf("application/zip")) },
                isComplete = { NativeLibrary.isFirmwareAvailable() },
                warningTitleId = R.string.install_firmware_warning,
                warningDescriptionId = R.string.install_firmware_warning_description,
                warningHelpLinkId = R.string.install_firmware_warning_help
            )
        )
        add(
            Step(
                R.string.eggns_add_game_folder,
                R.string.eggns_setup_games_hint,
                R.string.eggns_setup_select,
                optional = false,
                action = { getGamesDirectory.launch(null) },
                isComplete = { NativeConfig.getGameDirs().isNotEmpty() },
                warningTitleId = R.string.add_games_warning,
                warningDescriptionId = R.string.add_games_warning_description,
                warningHelpLinkId = R.string.add_games_warning_help
            )
        )
        add(
            Step(
                R.string.lossless_scaling,
                R.string.eggns_setup_lossless_hint,
                R.string.eggns_setup_select,
                optional = true,
                action = { getLosslessDll.launch(arrayOf("*/*")) },
                isComplete = { LosslessScalingHelper.isInstalled() }
            )
        )
    }

    private fun refreshSteps() {
        if (_binding == null) return
        val container = binding.setupSteps
        container.removeAllViews()

        val states = steps.map { it.isComplete() }
        val current = steps.indices.firstOrNull { !states[it] && !steps[it].optional }
        val dividerColor =
            MaterialColors.getColor(container, com.google.android.material.R.attr.colorOutline)
        val dividerInset = resources.getDimensionPixelSize(R.dimen.eggns_row_divider_inset)

        steps.forEachIndexed { index, step ->
            if (index > 0) {
                container.addView(
                    View(requireContext()).apply { setBackgroundColor(dividerColor) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                        marginStart = dividerInset
                    }
                )
            }

            val row = ItemSetupStepBinding.inflate(layoutInflater, container, false)
            val done = states[index]
            row.stepTitle.setText(step.titleId)
            row.stepDescription.text = if (step.optional) {
                getString(R.string.eggns_setup_optional) + " · " + getString(step.hintId)
            } else {
                getString(step.hintId)
            }

            row.stepCheck.setVisible(done)
            row.stepNumber.setVisible(!done)
            row.stepNumber.text = (index + 1).toString()
            val isCurrent = index == current
            row.stepNumber.setBackgroundResource(
                if (isCurrent) R.drawable.eggns_step_current else R.drawable.eggns_step_pending
            )
            row.stepNumber.setTextColor(
                MaterialColors.getColor(
                    row.stepNumber,
                    if (isCurrent) {
                        androidx.appcompat.R.attr.colorPrimary
                    } else {
                        com.google.android.material.R.attr.colorOnSurfaceVariant
                    }
                )
            )

            row.stepAction.setText(if (done) R.string.eggns_setup_done else step.actionId)
            row.stepAction.setOnClickListener { step.action() }
            row.stepRoot.setOnClickListener { step.action() }

            container.addView(row.root)
        }
    }

    private fun showPage(notifications: Boolean) {
        if (_binding == null) return
        showingNotificationsPage = notifications
        binding.pageNotifications.setVisible(notifications)
        binding.pageChecklist.setVisible(!notifications)
        binding.buttonSecondary.setVisible(notifications)
        binding.buttonContinue.setText(
            if (notifications) R.string.eggns_notifications_title else R.string.eggns_continue
        )
        binding.setupScroll.scrollTo(0, 0)
        if (!notifications) {
            refreshSteps()
        }
    }

    private fun onContinue() {
        val missing = steps.filter { !it.optional && !it.isComplete() }
        if (missing.isEmpty() || hasBeenWarned) {
            finishSetup()
            return
        }

        SetupWarningDialogFragment.newInstance(
            missing.map { it.warningTitleId }.toIntArray(),
            missing.map { it.warningDescriptionId }.toIntArray(),
            missing.map { it.warningHelpLinkId }.toIntArray(),
            0
        ).show(childFragmentManager, SetupWarningDialogFragment.TAG)
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            showPage(notifications = false)
            if (!it && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                PermissionDeniedDialogFragment().show(
                    childFragmentManager,
                    PermissionDeniedDialogFragment.TAG
                )
            }
        }

    val getProdKey =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { result ->
            if (result != null) {
                mainActivity.processKey(result, "keys")
                refreshSteps()
            }
        }

    val getFirmware =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { result ->
            if (result != null) {
                mainActivity.processFirmware(result) { refreshSteps() }
            }
        }

    val getLosslessDll =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { result ->
            if (result == null) {
                return@registerForActivityResult
            }

            val resultStrings = resources.getStringArray(R.array.losslessDllResults)
            ProgressDialogFragment.newInstance(
                requireActivity(),
                R.string.lossless_scaling_installing,
                false
            ) { _, _ ->
                val installResult = LosslessScalingHelper.install(result)
                if (installResult == LosslessScalingHelper.RESULT_OK) {
                    getString(R.string.lossless_scaling_install_success)
                } else {
                    MessageDialogFragment.newInstance(
                        titleId = R.string.lossless_scaling_install_failed,
                        descriptionString = resultStrings[installResult]
                    )
                }
            }.apply {
                onDialogComplete = { refreshSteps() }
            }.show(parentFragmentManager, ProgressDialogFragment.TAG)
        }

    val getGamesDirectory =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { result ->
            if (result != null) {
                mainActivity.processGamesDir(result)
            }
        }

    private fun finishSetup() {
        PreferenceManager.getDefaultSharedPreferences(YuzuApplication.appContext)
            .edit()
            .putBoolean(Settings.PREF_FIRST_APP_LAUNCH, false)
            .apply()

        gamesViewModel.reloadGames(directoriesChanged = true, firstStartup = false)

        mainActivity.finishSetup(binding.root.findNavController())
    }

    // Called by SetupWarningDialogFragment when the user skips the missing steps.
    fun pageForward() {
        if (_binding != null) {
            finishSetup()
        }
    }

    fun setPageWarned(@Suppress("UNUSED_PARAMETER") page: Int) {
        hasBeenWarned = true
    }

    private fun setInsets() =
        ViewCompat.setOnApplyWindowInsetsListener(
            binding.root
        ) { _: View, windowInsets: WindowInsetsCompat ->
            val barInsets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutoutInsets = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val spacing = resources.getDimensionPixelSize(R.dimen.spacing_large)
            binding.setupContent.updatePadding(top = barInsets.top + cutoutInsets.top + spacing)
            binding.setupFooter.updatePadding(bottom = barInsets.bottom + cutoutInsets.bottom + spacing)
            binding.root.updatePadding(
                left = barInsets.left + cutoutInsets.left,
                right = barInsets.right + cutoutInsets.right
            )
            windowInsets
        }
}
