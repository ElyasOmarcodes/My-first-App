# Dictionary build

`app/src/main/assets/dict/<lang>.lex.xz` holds words, counts and next-word
data in the KFX2 format read by `Lexicon.kt`. The scripts are in `lexicon/`:

- `count.cpp`, `ngram2.cpp`: count words and word pairs
- `build.py`, `build2.py`, `en2.py`: choose the words
- `clean.py`: drop misspellings and glued words
- `build_lex.py`: write the `.lex` file

`merge.py`, `typo_filter.py`, `wikifreq.py`, `charsets.py` and
`correction_test.kt` belong to the older word lists. Current checks are
`EngineTest` and `EngineBench` in `app/src/test`.
