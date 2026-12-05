# Chess Overlay Helper

Android 10+, ARM64 or ARMv7 with NEON. Build with JDK 17 and Android SDK 34.

```sh
./gradlew assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions also publishes the `app-debug` artifact.

## Usage

1. Allow drawing over other apps. Enable the accessibility service if using auto-play or the swipe demo.
2. Open a chessboard in its starting position. Start capture in Chess Overlay Helper and choose the entire screen.
3. Open the floating knight, tap **Калибровка доски**, drag the two handles to opposite corners of the board, and save. Move the knight outside the board crop.
4. Select the orientation or let the app infer it. Choose arrows or auto-play, then collapse the menu. Keep the board visible, with the same theme and orientation. Pause or close the overlay before changing boards.

The recognizer learns from the starting position and follows legal moves to preserve turn, castling rights and en passant. Start from a fresh board after switching games, changing themes, or losing track of a move. Theme recognition and touch behavior are dependent on the target board and its presentation. Use auto-play where automated moves are allowed.

## Stockfish

The ARM executables are the official Stockfish 19 Android releases. The build verifies the release archives using SHA-256 and packages them into the APK. Stockfish runs locally using UCI.

The corresponding upstream source and GPLv3 license are available from the [Stockfish 19 release](https://github.com/official-stockfish/Stockfish/releases/tag/sf_19) and [source tree](https://github.com/official-stockfish/Stockfish/tree/sf_19). The chess rules are supplied by [Chesslib](https://github.com/bhlangonijr/chesslib).
