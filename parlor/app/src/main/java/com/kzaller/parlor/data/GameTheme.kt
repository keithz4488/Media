package com.kzaller.parlor.data

/** In the order they are offered: the default, then by the year of the kind of game each one tips its hat to. */
enum class GameTheme(val label: String, val year: Int?) {
    VAPOR("Vapor Arcade", null),
    PADDLE("Paddle Battle", 1972), RAID("Space Raid", 1978), MAZE("Dot Muncher", 1980), LADDER("Barrel Climber", 1981),
    LIGHTS("Light Racers", 1982), BLOCKS("Falling Blocks", 1984), PLUMBER("Pipe Kingdom", 1985), QUEST("Hero Quest", 1986),
    HANDHELD("Pocket Handheld", 1989), RINGS("Ring Runner", 1991), FIGHTER("Street Brawl", 1992), DEMON("Hell Corridor", 1993),
    MONSTERS("Pocket Critters", 1996), STEALTH("Codename Stealth", 1998), HALO("Ring World", 2001), PORTAL("Test Chamber", 2007),
    MINER("Block Miner", 2011), FARM("Cozy Farm", 2016), ROYALE("Battle Drop", 2017), NEON("Neon City", 2020), EMBER("Golden Ember", 2022),
}
