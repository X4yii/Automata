# Changelog

All notable changes to Automata are documented in this file.

## [1.4.0-experimental] - 2026-12-29 (Beta Pre-release)

> [!WARNING]
> This is an **experimental beta** intended to test major architectural and UX decisions compared to `1.3.x`. It is **not recommended for serious survival worlds yet**.

### Added
- **AutomaStaff Command Center (`x4ui r1.0b8`):**
  - Redesigned `AutomaStaff` into a unified 2-column Command Center opened with **`Shift + Right-Click`** (plain right-click is reserved for future actions).
  - Added a virtual multi-item inventory picker (`0..35`) with click-to-toggle yellow selection highlights, ignoring stack quantities, `ESC` cancel support (closes selection mode without closing the screen), and server-validated `DELIVER_ITEM` instruction creation.
  - Added shared `StaffModeIcons`, `StaffRosterEntry`, `StaffRosterPanel`, `StaffToolsCard`, `StaffOrdersPanel`, `StaffCommandRpcHandler`, and virtual `ContainerAutomaStaff`.
- **Main Menu Beta Notice:**
  - Updated the left notice sign text in both `en_us` and `es_es` to clearly state that `1.4.0-experimental` is a beta for testing decisions vs. the previous version.
  - Added dynamic sign text auto-fitting (`computeTextFit`) and increased `MAX_SIGNS_TOTAL_WIDTH` (`248 → 288`) so notice text renders larger without truncation.
- **Navigation, Movement & Coordination:**
  - Added `DimensionSectionCache`, `CacheSnapshotViews`, `WorldSectionClassifier`, `PathSearchContext`, `PathSmoother`, `PathStitcher`, `RiskAssessor`, `RouteViabilityService`, `TerrainEditGate`, and transition helpers (`FlightTransitions`, `GroundTransitions`, `ParkourTransitions`, `ScaffoldTransitions`, `NavigationSnapHelper`).
  - Added `GroundEdgeGuard`, `GroundLocomotion`, `WaypointAdvancer`, `PathStepExecutor`, `AirEscapeFinder`, `PathHorizonChecker`, `FlightSteeringMath`, `GoalSlotSpreader`, `SquadSpacingController`, `ParkourAttemptTracker`, `ParkourExecutionHelper`, `HazardBlockClassifier`, `JumpFeasibility`, `LocomotionContext`, `MovementIntent`, and `movement/construction/*`.
  - Added squad coordination modules: `SquadSectorAllocator`, `SquadSectorStore`, `BlockReservationStore`, `BuildClaimStore`, `BuilderElection`, `ParkourSlotCoordinator`, `RouteProtectionRegistry`, `SquadAlertStore`, `SquadExchangeStore`.
  - Added `AutomatonLifecycleGuard`, `AutomatonRegistryData`, `AutomatonRegistryRecord`, and `ModdedCapabilityHelper`.
- **Testing:**
  - Added `Compatibility13NbtTest`, `WorkGoalRunnerTest`, `LangKeysVerificationTest`, `ModdedCapabilityHelperTest`, `SquadSectorAllocatorTest`, `StaffAndRelease14RegressionTest`, `CooperativeConstructionAndParkourTest`, `PathControllerTest`, `SquadSpacingControllerTest`, `PathStitcherTest`, and `AutomatonLifecycleGuardTest`.

### Changed
- **Architectural Modularization:**
  - Split `WorldCacheManager`, `LogisticsService`, `AutomatonAIContext`, `EntityAutomaton` (`AutomatonItemPickup`), `FarmerJob`, `TunnelJob`, `MineJob`, `LumberjackJob`, `HumanMovementController`, `SwimController`, `PathController`, `FlightController`, and `SquadSpacingController` into smaller, focused components.
  - Extracted staff command RPC handling out of `AutomataMod` into `StaffCommandRpcHandler`.
  - Aligned `AutomaDevStaff` (`GuiStaffModeScreen`) into a clean 3-column layout (index, icon button, description).
  - Updated `mod_version` to `1.4.0-experimental`.

### Fixed
- **Human Movement:**
  - Fixed inverted fallback vector in `GroundEdgeGuard.findSafeLevelDirection`.
  - Added bounded target-distance edge checks (`isDirectionSafeToTarget`) and re-enabled `PATH_INPUT_MAX_STEP` blending in `MotorController`.
  - Fixed `BACK_OFF` / `HOLD_HEADWAY` timeouts in `GroundLocomotion` to call `clearPath()` instead of aborting at a blocked position.
- **AutomaStaff UI:**
  - Moved vanilla `ContainerAutomaStaff` slots offscreen (`-10000`) to prevent ghost item rendering/clicks over the roster panel.
  - Fixed roster row clipping (`ROW_HEIGHT = 40`), removed nested double blue borders, changed `Follow All` / `Stay All` to secondary buttons, separated `Unbind Bot` from `X`, and improved toggle label contrast.
  - Fixed stretched 9×4 inventory picker cells by enforcing explicit fixed cell dimensions inside rows and suppressing stack count overlays.

### Compatibility
- Maintained minimal backward compatibility for `1.3.x` automaton inventory NBT (`Compatibility13NbtTest`).

### Previous Releases
- **1.4.0**: Aerial utility tactics, domain-aware squad targeting (`CombatDomain`), hardened 3D flight pathing, generic `UtilityArbiter` with hysteresis.
- **1.3.0**: Aqua Acrobatics swimming, Wings 3D flight and aerial combat, Baubles/SRP/Spartan hardening, reactive `x4ui` GUI.
- **1.2.0 / 1.1.0 / 1.0.0**: Core 3D A* pathfinding, squad blackboard, logistics, and initial releases.

**Full Changelog**: https://github.com/X4yii/Automata/compare/1.3.0...1.4.0-experimental
