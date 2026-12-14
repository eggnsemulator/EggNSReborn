// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.ui

import android.annotation.SuppressLint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import org.yuzu.yuzu_emu.R
import org.yuzu.yuzu_emu.YuzuApplication
import org.yuzu.yuzu_emu.databinding.CardGameTileBinding
import org.yuzu.yuzu_emu.databinding.FragmentHomeBinding
import org.yuzu.yuzu_emu.model.Game
import org.yuzu.yuzu_emu.model.GamesViewModel
import org.yuzu.yuzu_emu.model.HomeViewModel
import org.yuzu.yuzu_emu.ui.main.MainActivity
import org.yuzu.yuzu_emu.utils.GameIconUtils
import org.yuzu.yuzu_emu.utils.GameLauncher
import org.yuzu.yuzu_emu.utils.ViewUtils.setVisible
import org.yuzu.yuzu_emu.utils.collect

/** The Egg NS Reborn home screen: the game to continue, then rows of games. */
class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val gamesViewModel: GamesViewModel by activityViewModels()
    private val homeViewModel: HomeViewModel by activityViewModels()

    private val preferences =
        PreferenceManager.getDefaultSharedPreferences(YuzuApplication.appContext)

    private val recentAdapter = TileAdapter()
    private val switch2Adapter = TileAdapter()
    private val switchAdapter = TileAdapter()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        homeViewModel.setStatusBarShadeVisibility(true)

        binding.rowRecent.adapter = recentAdapter
        binding.rowSwitch2.adapter = switch2Adapter
        binding.rowSwitch.adapter = switchAdapter

        val showLibrary = View.OnClickListener { (requireActivity() as MainActivity).showLibrary() }
        binding.buttonSearch.setOnClickListener(showLibrary)
        binding.seeAllRecent.setOnClickListener(showLibrary)
        binding.seeAllSwitch2.setOnClickListener(showLibrary)
        binding.seeAllSwitch.setOnClickListener(showLibrary)
        binding.buttonAddFolder.setOnClickListener {
            (requireActivity() as MainActivity).getGamesDirectory.launch(null)
        }

        binding.continueBackdrop.setRenderEffect(
            RenderEffect.createBlurEffect(48f, 48f, Shader.TileMode.CLAMP)
        )

        gamesViewModel.games.collect(viewLifecycleOwner) { render() }
        gamesViewModel.isReloading.collect(viewLifecycleOwner) { render() }

        setInsets()
    }

    override fun onResume() {
        super.onResume()
        // Play times change while a game runs: refresh "continue playing" on return.
        if (_binding != null) {
            render()
        }
    }

    private fun lastPlayed(game: Game): Long = preferences.getLong(game.keyLastPlayedTime, 0L)

    private fun render() {
        if (_binding == null) return
        val games = gamesViewModel.games.value
        val loading = gamesViewModel.isReloading.value

        val recent = games.filter { lastPlayed(it) > 0L }.sortedByDescending { lastPlayed(it) }
        val featured = recent.firstOrNull() ?: games.firstOrNull()

        binding.cardEmpty.setVisible(games.isEmpty() && !loading)
        binding.loadingState.setVisible(games.isEmpty() && loading)
        binding.loadingBar.setVisible(games.isNotEmpty() && loading)
        binding.labelContinue.setVisible(featured != null)
        binding.cardContinue.setVisible(featured != null)
        if (featured != null) {
            bindFeatured(featured)
        }

        bindRow(binding.sectionRecent, recentAdapter, recent.take(12))
        bindRow(binding.sectionSwitch2, switch2Adapter, games.filter { it.isSwitch2 }.sortedBy { it.title })
        bindRow(binding.sectionSwitch, switchAdapter, games.filter { !it.isSwitch2 }.sortedBy { it.title })
    }

    private fun bindFeatured(game: Game) {
        GameIconUtils.loadGameIcon(game, binding.continueIcon)
        GameIconUtils.loadGameIcon(game, binding.continueBackdrop)
        binding.continueTitle.text = game.title
        binding.continuePlatform.setVisible(game.isSwitch2)

        val played = lastPlayed(game)
        binding.continueSubtitle.text = if (played > 0L) {
            val ago = DateUtils.getRelativeTimeSpanString(
                played,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            )
            getString(R.string.eggns_played_when, ago.toString().replaceFirstChar { it.lowercase() })
        } else {
            getString(R.string.eggns_not_played_yet)
        }

        binding.cardContinue.setOnClickListener {
            GameLauncher.openGamePage(findNavController(), game)
        }
        binding.buttonPlay.setOnClickListener {
            GameLauncher.launch(requireActivity() as AppCompatActivity, findNavController(), game)
        }
    }

    private fun bindRow(section: View, adapter: TileAdapter, games: List<Game>) {
        section.setVisible(games.isNotEmpty())
        adapter.submit(games)
    }

    private fun setInsets() =
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            binding.homeContent.updatePadding(
                left = bars.left + cutout.left,
                right = bars.right + cutout.right
            )
            binding.homeHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = maxOf(bars.top, cutout.top) +
                    resources.getDimensionPixelSize(R.dimen.spacing_med)
            }
            windowInsets
        }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private inner class TileAdapter : RecyclerView.Adapter<TileAdapter.TileHolder>() {
        private var items: List<Game> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(games: List<Game>) {
            if (games == items) return
            items = games
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileHolder =
            TileHolder(CardGameTileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: TileHolder, position: Int) = holder.bind(items[position])

        inner class TileHolder(private val tile: CardGameTileBinding) :
            RecyclerView.ViewHolder(tile.root) {
            fun bind(game: Game) {
                GameIconUtils.loadGameIcon(game, tile.tileImage)
                tile.tileTitle.text = game.title
                tile.tileRoot.contentDescription = game.title
                tile.tileRoot.setOnClickListener {
                    GameLauncher.openGamePage(findNavController(), game)
                }
                tile.tileRoot.setOnLongClickListener {
                    GameLauncher.launch(requireActivity() as AppCompatActivity, findNavController(), game)
                    true
                }
            }
        }
    }
}
