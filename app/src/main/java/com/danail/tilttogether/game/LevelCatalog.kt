package com.danail.tilttogether.game

internal val GAME_LEVELS = listOf(
    GameLevel(
        name = "Warm-up",
        description = "Learn precise tilt control around a connected wall.",
        difficulty = Difficulty.EASY,
        start = BallPosition(0.18f, 0.18f),
        goal = BallPosition(0.82f, 0.82f),
        timeLimitSeconds = 45,
        parTimeSeconds = 32,
        expertTimeSeconds = 22,
        obstacles = listOf(
            Obstacle(0.32f, 0.06f, 0.39f, 0.57f),
            Obstacle(0.39f, 0.50f, 0.75f, 0.57f),
            Obstacle(0.68f, 0.28f, 0.75f, 0.57f)
        ),
        tutorialTips = listOf(
            TutorialTip("tilt", "TILT TO MOVE", "Gently tilt the phone to guide the ball."),
            TutorialTip("wall-overload", "AVOID RAPID HITS", "Three quick wall hits briefly slow the ball.")
        )
    ),
    GameLevel(
        name = "Zigzag",
        description = "Collect the key and slip above the sweeping gate.",
        difficulty = Difficulty.EASY,
        start = BallPosition(0.12f, 0.15f),
        goal = BallPosition(0.86f, 0.84f),
        timeLimitSeconds = 60,
        parTimeSeconds = 45,
        expertTimeSeconds = 32,
        obstacles = listOf(
            Obstacle(0.00f, 0.29f, 0.60f, 0.35f),
            Obstacle(0.40f, 0.56f, 1.00f, 0.62f),
            Obstacle(0.00f, 0.78f, 0.62f, 0.85f)
        ),
        movingObstacles = listOf(
            MovingObstacle(Obstacle(0.43f, 0.47f, 0.52f, 0.53f), MovementAxis.HORIZONTAL, 0.28f, 4.5f)
        ),
        collectibles = listOf(Collectible("zigzag-key", BallPosition(0.85f, 0.40f))),
        tutorialTips = listOf(
            TutorialTip("keys", "COLLECT THE KEY", "The goal stays locked until every key is collected."),
            TutorialTip("moving-obstacles", "WATCH THE BARRIERS", "Moving barriers remove one heart and reset the ball.")
        )
    ),
    GameLevel(
        name = "Axis Relay",
        description = "Switch between top and bottom routes to collect both keys.",
        difficulty = Difficulty.MEDIUM,
        start = BallPosition(0.12f, 0.18f),
        goal = BallPosition(0.88f, 0.82f),
        timeLimitSeconds = 70,
        parTimeSeconds = 54,
        expertTimeSeconds = 40,
        obstacles = listOf(
            Obstacle(0.27f, 0.00f, 0.34f, 0.68f),
            Obstacle(0.47f, 0.32f, 0.54f, 1.00f),
            Obstacle(0.67f, 0.00f, 0.74f, 0.68f)
        ),
        movingObstacles = listOf(
            MovingObstacle(Obstacle(0.34f, 0.28f, 0.40f, 0.35f), MovementAxis.VERTICAL, 0.18f, 4.2f),
            MovingObstacle(Obstacle(0.61f, 0.70f, 0.67f, 0.77f), MovementAxis.VERTICAL, 0.18f, 3.4f, 0.5f)
        ),
        collectibles = listOf(
            Collectible("relay-key-left", BallPosition(0.40f, 0.82f)),
            Collectible("relay-key-right", BallPosition(0.60f, 0.18f))
        )
    ),
    GameLevel(
        name = "Neon Gates",
        description = "Thread two alternating gates and secure the center key.",
        difficulty = Difficulty.MEDIUM,
        start = BallPosition(0.10f, 0.15f),
        goal = BallPosition(0.90f, 0.85f),
        timeLimitSeconds = 80,
        parTimeSeconds = 62,
        expertTimeSeconds = 47,
        obstacles = listOf(
            Obstacle(0.25f, 0.00f, 0.32f, 0.62f),
            Obstacle(0.68f, 0.38f, 0.75f, 1.00f)
        ),
        movingObstacles = listOf(
            MovingObstacle(Obstacle(0.32f, 0.67f, 0.46f, 0.74f), MovementAxis.HORIZONTAL, 0.17f, 4.6f),
            MovingObstacle(Obstacle(0.54f, 0.25f, 0.68f, 0.32f), MovementAxis.HORIZONTAL, 0.17f, 3.8f, 0.5f)
        ),
        collectibles = listOf(Collectible("gates-key", BallPosition(0.50f, 0.50f))),
        hazards = listOf(
            HazardZone("gates-hazard", Obstacle(0.40f, 0.59f, 0.60f, 0.68f))
        ),
        tutorialTips = listOf(
            TutorialTip("hazards", "DANGER ZONE", "Red hazard zones remove one heart and respawn the ball.")
        )
    ),
    GameLevel(
        name = "Cross Current",
        description = "Take the upper key, save the center checkpoint and loop back for the lower key.",
        difficulty = Difficulty.HARD,
        start = BallPosition(0.10f, 0.12f),
        goal = BallPosition(0.90f, 0.88f),
        timeLimitSeconds = 90,
        parTimeSeconds = 72,
        expertTimeSeconds = 55,
        obstacles = listOf(
            Obstacle(0.00f, 0.36f, 0.38f, 0.43f),
            Obstacle(0.62f, 0.36f, 1.00f, 0.43f),
            Obstacle(0.46f, 0.57f, 0.53f, 1.00f)
        ),
        movingObstacles = listOf(
            MovingObstacle(Obstacle(0.43f, 0.18f, 0.57f, 0.25f), MovementAxis.HORIZONTAL, 0.25f, 4.8f),
            MovingObstacle(Obstacle(0.24f, 0.66f, 0.38f, 0.73f), MovementAxis.VERTICAL, 0.18f, 4.0f, 0.25f)
        ),
        collectibles = listOf(
            Collectible("current-key-top", BallPosition(0.78f, 0.18f)),
            Collectible("current-key-bottom", BallPosition(0.25f, 0.82f))
        ),
        hazards = listOf(
            HazardZone("current-hazard-left", Obstacle(0.08f, 0.56f, 0.20f, 0.72f)),
            HazardZone("current-hazard-right", Obstacle(0.70f, 0.56f, 0.82f, 0.72f))
        ),
        checkpoints = listOf(
            Checkpoint("current-checkpoint", BallPosition(0.50f, 0.50f))
        ),
        tutorialTips = listOf(
            TutorialTip("checkpoints", "ACTIVATE CHECKPOINTS", "Touch a cyan checkpoint to update your respawn point.")
        )
    ),
    GameLevel(
        name = "Stillwater",
        description = "Hold the gold switch for 2 seconds. Cross the gate, take the key and dodge the patrol.",
        difficulty = Difficulty.MEDIUM,
        start = BallPosition(0.10f, 0.82f),
        goal = BallPosition(0.90f, 0.15f),
        timeLimitSeconds = 80,
        parTimeSeconds = 53,
        expertTimeSeconds = 31,
        obstacles = listOf(
            Obstacle(0.235f, 0.29f, 0.28f, 1f),
            Obstacle(0.48f, 0f, 0.53f, 0.67f),
            Obstacle(0.53f, 0.29f, 0.79f, 0.35f),
            Obstacle(0.73f, 0.60f, 0.78f, 1f)
        ),
        pressureSwitch = PressureSwitch(BallPosition(0.38f, 0.35f), Obstacle(0.48f, 0.67f, 0.53f, 1f)),
        hazards = listOf(
            HazardZone("stillwater-bend", Obstacle(0.28f, 0.54f, 0.36f, 0.65f)),
            HazardZone("stillwater-bay", Obstacle(0.81f, 0.62f, 0.91f, 0.74f))
        ),
        movingObstacles = listOf(
            MovingObstacle(Obstacle(0.80f, 0.40f, 0.86f, 0.50f), MovementAxis.VERTICAL, 0.13f, 4.2f)
        ),
        collectibles = listOf(Collectible("stillwater-key", BallPosition(0.63f, 0.84f))),
        checkpoints = listOf(Checkpoint("stillwater-crossing", BallPosition(0.63f, 0.48f))),
        tutorialTips = listOf(
            TutorialTip("switch", "HOLD THE SWITCH", "Keep the whole ball inside the gold ring until it fills. The gate stays open.")
        )
    ),
    GameLevel(
        name = "Orbit",
        description = "Circle the vault for three keys. Hold the top switch for 2 seconds to open the lower entrance.",
        difficulty = Difficulty.HARD,
        start = BallPosition(0.10f, 0.84f),
        goal = BallPosition(0.50f, 0.48f),
        timeLimitSeconds = 90,
        parTimeSeconds = 57,
        expertTimeSeconds = 35,
        obstacles = listOf(
            Obstacle(0.23f, 0.28f, 0.77f, 0.34f),
            Obstacle(0.23f, 0.28f, 0.27f, 0.72f),
            Obstacle(0.73f, 0.28f, 0.77f, 0.72f),
            Obstacle(0.23f, 0.66f, 0.42f, 0.72f),
            Obstacle(0.58f, 0.66f, 0.77f, 0.72f)
        ),
        pressureSwitch = PressureSwitch(BallPosition(0.50f, 0.14f), Obstacle(0.42f, 0.66f, 0.58f, 0.72f)),
        hazards = listOf(
            HazardZone("orbit-west", Obstacle(0.13f, 0.44f, 0.23f, 0.58f)),
            HazardZone("orbit-south", Obstacle(0.62f, 0.72f, 0.73f, 0.84f))
        ),
        movingObstacles = listOf(
            MovingObstacle(Obstacle(0.28f, 0.12f, 0.34f, 0.21f), MovementAxis.HORIZONTAL, 0.08f, 3.5f),
            MovingObstacle(Obstacle(0.79f, 0.46f, 0.87f, 0.54f), MovementAxis.VERTICAL, 0.16f, 3.2f)
        ),
        collectibles = listOf(
            Collectible("orbit-nw", BallPosition(0.10f, 0.15f)),
            Collectible("orbit-ne", BallPosition(0.90f, 0.15f)),
            Collectible("orbit-se", BallPosition(0.90f, 0.84f))
        ),
        checkpoints = listOf(Checkpoint("orbit-save", BallPosition(0.66f, 0.14f)))
    ),
    GameLevel(
        name = "Supernova",
        description = "Spiral out from the center. Take all three keys and hold the switch for 2 seconds to escape.",
        difficulty = Difficulty.HARD,
        start = BallPosition(0.50f, 0.55f),
        goal = BallPosition(0.09f, 0.88f),
        timeLimitSeconds = 105,
        parTimeSeconds = 70,
        expertTimeSeconds = 43,
        obstacles = listOf(
            Obstacle(0.18f, 0.22f, 0.225f, 1f),
            Obstacle(0.18f, 0.22f, 0.815f, 0.275f),
            Obstacle(0.775f, 0.22f, 0.815f, 0.72f),
            Obstacle(0.355f, 0.665f, 0.815f, 0.72f),
            Obstacle(0.355f, 0.40f, 0.395f, 0.72f),
            Obstacle(0.355f, 0.40f, 0.64f, 0.45f)
        ),
        pressureSwitch = PressureSwitch(BallPosition(0.29f, 0.51f), Obstacle(0.18f, 0f, 0.225f, 0.22f)),
        hazards = listOf(
            HazardZone("nova-west", Obstacle(0.10f, 0.60f, 0.18f, 0.69f)),
            HazardZone("nova-south", Obstacle(0.64f, 0.72f, 0.73f, 0.86f)),
            HazardZone("nova-east-hazard", Obstacle(0.815f, 0.34f, 0.91f, 0.46f))
        ),
        movingObstacles = listOf(
            MovingObstacle(Obstacle(0.43f, 0.72f, 0.49f, 0.84f), MovementAxis.HORIZONTAL, 0.10f, 3.7f),
            MovingObstacle(Obstacle(0.68f, 0.12f, 0.74f, 0.22f), MovementAxis.HORIZONTAL, 0.11f, 3f),
            MovingObstacle(Obstacle(0f, 0.30f, 0.07f, 0.37f), MovementAxis.VERTICAL, 0.10f, 3.4f)
        ),
        collectibles = listOf(
            Collectible("nova-inner", BallPosition(0.50f, 0.335f)),
            Collectible("nova-east", BallPosition(0.94f, 0.55f)),
            Collectible("nova-north", BallPosition(0.33f, 0.11f))
        ),
        checkpoints = listOf(
            Checkpoint("nova-save-south", BallPosition(0.29f, 0.84f)),
            Checkpoint("nova-save-north", BallPosition(0.92f, 0.12f))
        )
    )
)
