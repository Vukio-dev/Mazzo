# PROTOTYPE: test scanning with real cards

Throwaway. Answers [Test scanning with real cards](https://github.com/Vukio-dev/Mazzo/issues/17): how well a phone reads the number on physical One Piece cards.

```sh
python3 cards.py                                  # card numbers to check readings against (Bandai's data, not committed)
echo 'sdk.dir=/opt/android-sdk' > local.properties
./gradlew installDebug                            # phone connected with USB debugging
# ...test, then:
mkdir -p results && adb pull /sdcard/Android/data/com.vukio.mazzo.scantest/files/log.tsv results/
python3 report.py results/log.tsv
```

**One card at a time:** pick the condition (first button of the second row), show a card, tap Right, Wrong or Not read.
**Counting:** tap Count, pass cards waiting for the signal on each, tap Stop, type how many cards you really showed.

The log keeps every frame. `replay.py` repeats the count with other thresholds. Do not commit logs: they hold card text and anything else the camera saw.

`Matcher.kt` is the part worth reading: it recognises a card by all its printed text, with the number as a tie-breaker.
