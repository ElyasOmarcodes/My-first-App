# Dictionary build

`app/src/main/assets/dict/<lang>.kfp` holds words, counts and next-word data:
the KFX2 format read by `Lexicon.kt`, packed by `lexpack.c` and unpacked on
the phone by `LexUnpack.kt`. After building a `.lex`, pack it:

    gcc -O2 -fwrapv -o lexpack lexicon/lexpack.c -lm
    ./lexpack p ps.lex ps.kfp    # and raise LEXICON_VERSION in WordStore.kt

 The scripts are in `lexicon/`:

- `count.cpp`, `ngram2.cpp`: count words and word pairs
- `build.py`, `build2.py`, `en2.py`: choose the words
- `clean.py`: drop misspellings and glued words
- `build_lex.py`: write the `.lex` file
- `lexpack.c`: pack it (lossless; about a fifth smaller than `xz -9e`)

`merge.py`, `typo_filter.py`, `wikifreq.py`, `charsets.py` and
`correction_test.kt` belong to the older word lists. Current checks are
`EngineTest` and `EngineBench` in `app/src/test`.
