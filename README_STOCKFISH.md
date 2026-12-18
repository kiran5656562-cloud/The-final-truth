# Bundling Native Stockfish (UCI) in BoardPilot

BoardPilot includes a real UCI subprocess driver (`StockfishUciEngine`) that talks to a bundled native Stockfish executable over stdin/stdout without needing any API key or network access.

In compliance with Google Play Dynamic Code Loading (DCL) rules, BoardPilot **never downloads executables at runtime**.

## Default Behavior

If no native binary is bundled, `EngineManager` transparently runs the embedded pure-Kotlin `EmbeddedUciEngine` (iterative deepening alpha-beta negamax, quiescence search, transposition table, killer moves, and skill scaling) and displays `Embedded Engine (Local Alpha-Beta)` in the UI.

## Enabling Native Stockfish

1. Build or obtain Android NDK builds of Stockfish (official GPLv3 source: https://github.com/official-stockfish/Stockfish) for:
   - `arm64-v8a`
   - `armeabi-v7a` (optional)
   - `x86_64` (optional, for emulators)
2. Name each executable `libstockfish.so` (required so Android extracts and marks it executable inside `nativeLibraryDir`).
3. Place them under:
   ```text
   app/src/main/jniLibs/arm64-v8a/libstockfish.so
   app/src/main/jniLibs/armeabi-v7a/libstockfish.so
   app/src/main/jniLibs/x86_64/libstockfish.so
   ```
4. Rebuild the APK locally or via `.github/workflows/android-build.yml`.
5. Launch BoardPilot — it will automatically detect `libstockfish.so`, run the UCI handshake (`uci` / `isready`), and display `Stockfish Native (UCI)`.
