package dev.phantomwatch.social

internal object AnonNames {
    private val adjectives = listOf(
        "Agile", "Ample", "Ancient", "Breezy", "Brisk", "Calm", "Cheerful", "Clever",
        "Cloudy", "Cosmic", "Cozy", "Crisp", "Curious", "Dapper", "Daring", "Drowsy",
        "Dusty", "Eager", "Electric", "Fancy", "Fearless", "Fizzy", "Fluffy", "Foggy",
        "Gentle", "Gigantic", "Glossy", "Golden", "Graceful", "Grumpy", "Hazy", "Hidden",
        "Humble", "Icy", "Jolly", "Keen", "Lively", "Lucky", "Lunar", "Mellow",
        "Merry", "Mighty", "Misty", "Nimble", "Noble", "Peppy", "Plucky", "Polar",
        "Proud", "Quiet", "Rapid", "Rustic", "Sassy", "Shiny", "Silent", "Sleepy",
        "Sly", "Snappy", "Solar", "Sonic", "Sparkly", "Speedy", "Spicy", "Steady",
        "Sunny", "Swift", "Tidy", "Tiny", "Vivid", "Wandering", "Wiggly", "Wild",
        "Windy", "Witty", "Zesty", "Zippy",
    )

    private val animals = listOf(
        "Alpaca", "Antelope", "Badger", "Bat", "Bear", "Beaver", "Bee", "Beetle",
        "Bison", "Bobcat", "Buffalo", "Camel", "Capybara", "Cardinal", "Chameleon",
        "Cheetah", "Chipmunk", "Cobra", "Condor", "Cougar", "Coyote", "Crane",
        "Cricket", "Crow", "Deer", "Dingo", "Dolphin", "Donkey", "Dove", "Dragonfly",
        "Duck", "Eagle", "Eel", "Emu", "Falcon", "Ferret", "Finch", "Firefly",
        "Flamingo", "Fox", "Frog", "Gazelle", "Gecko", "Gerbil", "Giraffe", "Goat",
        "Goose", "Gopher", "Gorilla", "Grasshopper", "Hamster", "Hare", "Hawk",
        "Hedgehog", "Heron", "Hippo", "Hornet", "Hummingbird", "Hyena", "Ibex",
        "Iguana", "Jackal", "Jaguar", "Jellyfish", "Kangaroo", "Kestrel",
        "Kingfisher", "Koala", "Ladybug", "Lemur", "Leopard", "Lizard", "Llama",
        "Lobster", "Lynx", "Magpie", "Marmot", "Meerkat", "Mink", "Mole", "Mongoose",
        "Monkey", "Moose", "Moth", "Mouse", "Narwhal", "Newt", "Ocelot", "Octopus",
        "Okapi", "Opossum", "Orca", "Ostrich", "Otter", "Owl", "Oyster", "Panda",
        "Panther", "Parrot", "Peacock", "Pelican", "Penguin", "Pheasant", "Pig",
        "Pigeon", "Piranha", "Platypus", "Pony", "Porcupine", "Porpoise", "Puffin",
        "Puma", "Quail", "Quokka", "Rabbit", "Raccoon", "Ram", "Raven", "Reindeer",
        "Rhino", "Robin", "Salamander", "Salmon", "Scorpion", "Seagull", "Seal",
        "Shark", "Sheep", "Shrimp", "Skunk", "Sloth", "Snail", "Snake", "Sparrow",
        "Spider", "Squid", "Squirrel", "Starfish", "Stork", "Swan", "Tapir",
        "Termite", "Tiger", "Toad", "Tortoise", "Toucan", "Trout", "Turkey",
        "Turtle", "Vulture", "Walrus", "Wasp", "Weasel", "Whale", "Wolf",
        "Wolverine", "Wombat", "Woodpecker", "Worm", "Yak", "Zebra",
    )

    // shortcut: editing either list changes existing names
    fun forId(id: String): String {
        val h = id.hashCode()
        return adjectives[((h ushr 16) and 0x7fff) % adjectives.size] +
            animals[(h and 0x7fff) % animals.size]
    }
}
