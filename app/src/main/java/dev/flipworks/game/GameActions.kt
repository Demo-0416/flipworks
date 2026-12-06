package dev.flipworks.game

import dev.flipworks.sim.Ability
import dev.flipworks.sim.Skill
import dev.flipworks.sim.Tier
import dev.flipworks.sim.Upgrade

/** What the panels can ask of the game. Calls arrive on the UI thread and run on the frame loop. */
interface GameActions {
    fun buyTier(tier: Tier)

    fun buyBot()

    fun buyRecycler()

    fun buyUpgrade(upgrade: Upgrade)

    fun buySkill(skill: Skill)

    fun unlockAbility(ability: Ability)

    fun cast(ability: Ability)

    fun refill(ability: Ability)

    fun goPublic()

    fun setAutoCast(on: Boolean)

    fun setMusic(on: Boolean)

    fun setSound(on: Boolean)

    /** Moves the table back in front of the player; it turns only if they now face well away from it. */
    fun recenter()

    /** Raises the table by [cm], or lowers it when negative. */
    fun raiseTable(cm: Int)

    /** Leaves the title screen and starts playing, turning the table to face the player. */
    fun start()

    /** Clears the save and starts a fresh run, keeping settings. */
    fun newGame()

    fun show(screen: Screen)
}

/** Which of the game's screens is up. The table and its panels only take input while playing. */
enum class Screen {
    TITLE,
    PLAY,
    SETTINGS,
}

/** Stand-in until the scene and its session exist; panels render before the first frame. */
object NoActions : GameActions {
    override fun buyTier(tier: Tier) = Unit

    override fun buyBot() = Unit

    override fun buyRecycler() = Unit

    override fun buyUpgrade(upgrade: Upgrade) = Unit

    override fun buySkill(skill: Skill) = Unit

    override fun unlockAbility(ability: Ability) = Unit

    override fun cast(ability: Ability) = Unit

    override fun refill(ability: Ability) = Unit

    override fun goPublic() = Unit

    override fun setAutoCast(on: Boolean) = Unit

    override fun setMusic(on: Boolean) = Unit

    override fun setSound(on: Boolean) = Unit

    override fun recenter() = Unit

    override fun raiseTable(cm: Int) = Unit

    override fun start() = Unit

    override fun newGame() = Unit

    override fun show(screen: Screen) = Unit
}
