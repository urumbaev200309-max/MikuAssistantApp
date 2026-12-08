# Движки модулей

**Шахматы** запускают настоящий Stockfish 17.1 (UCI, полная сила, NNUE встроена в бинарник).
Файл `libstockfish.so` кладётся в `app/src/main/jniLibs/arm64-v8a/`. GitHub Actions скачивает его сам
(шаг «Download Stockfish» в `.github/workflows/build-apk.yml`).

Локальная сборка: скачай `stockfish-android-armv8.tar` со страницы релиза sf_17.1
(https://github.com/official-stockfish/Stockfish/releases), достань бинарник, положи как
`app/src/main/jniLibs/arm64-v8a/libstockfish.so` и собери `gradle assembleDebug`.
(Для старых телефонов без dotprod подходит именно `armv8`.)

**Настольные игры** (крестики-нолики, 4 в ряд, судоку) — встроенные решатели в `Engines.kt`, ничего качать не нужно.

Агент вызывает движок действием `engine` (target = chess | tictactoe | connect4 | sudoku, text = позиция),
результат попадает в историю шагов, и Мику делает ход нажатиями.
