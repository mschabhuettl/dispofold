# Files of old releases

Every backup and every dataset a release ever wrote stays readable: `OldReleaseFilesTest` checks, restores or imports
each file here (docs/datenformat.md, "Alte Sicherungen bleiben lesbar"). The files were written by the releases in
their names, unchanged since. Never edit one and never make one with a later version; when the test fails, the program
is at fault.

Invented data only: the small dataset of each release's own tag
(`tests/fixtures/synthetic/small-dataset-2027-01.synthetic.json`, 20 people). The password of every backup is
`Sicherung aus alten Zeiten`.

`<name>.expected.json` holds what the same release answered over its API right after it wrote the file: number and
SHA-256 of the entries of each list (over the fields every release has), rules, corrections, accounts of the closed month,
status and score of each plan. It is not what a later version reads.

| File | Written by | Bytes | SHA-256 |
|---|---|---|---|
| `backup-v1-0.58.0.dfsicherung` | 0.58.0 | 31431 | `377a2dd07ccd4151a5228af65c5c67a47c35215a91cd76c63325a31743aba576` |
| `backup-v2-0.80.0.dfsicherung` | 0.80.0 | 31343 | `9f8610250e823e59816131ff65d5b53c85fbc033082faeb2535ad3bc20306b81` |
| `backup-v3-0.81.0.dfsicherung` | 0.81.0 | 31482 | `c12976e267aba1ece2b4905fa2cfbe0a5346e3a673b0103390416e83b7cf3b0e` |
| `backup-v3-0.83.0.dfsicherung` | 0.83.0 | 31448 | `149928b490efc23104785a7f199a6f554159aeba388546a3c39eba200c3fa5f8` |
| `dataset-v2-0.2.0.json` | 0.2.0 | 78530 | `6210d0ce31c6e2a3bfd80ade46ac283d97f3e5678c80d11efeb43f87a90308e7` |
| `dataset-v3-0.80.0.json` | 0.80.0 | 78880 | `a2270ad67435f0751f2838022bd6b520b42326d0b7af7e7d85b4b83ae757f21e` |
| `dataset-v4-0.81.0.json` | 0.81.0 | 78967 | `81b8d50d1a9f5d0fc62c620e67b7a54a60c736745ce0ced09a2a6192fc835aec` |
| `dataset-v4-0.83.0.json` | 0.83.0 | 78982 | `1681755267fa15f2a457b1bfd6e276bfe9b72e53f3ab4c341600e0fe0f3a0152` |

The releases ran as their published server image on an empty PostgreSQL 17:

| Release | Why this one | Command | Image |
|---|---|---|---|
| 0.2.0 | the first release with a dataset export | `tools/compat/make-fixture.py 0.2.0 backend/src/test/resources/compat dataset` | `ghcr.io/mschabhuettl/dispofold-backend@sha256:17cac42a3fa8c254676eec68215aec1574956d8639836791353957762cd92220` |
| 0.58.0 | the first release with a full backup (version 1, schema 11) | `tools/compat/make-fixture.py 0.58.0 backend/src/test/resources/compat backup` | `ghcr.io/mschabhuettl/dispofold-backend@sha256:4101c4bf40656a3ab926adfec58ecadcdb6576b8c6081752f86ee50d2044aeb3` |
| 0.80.0 | the first with a resting shift (dataset 3, backup 2) and the last before demand on the day after | `tools/compat/make-fixture.py 0.80.0 backend/src/test/resources/compat` | `ghcr.io/mschabhuettl/dispofold-backend@sha256:3c26c254c23be818efadea035c8306b3710bfe3f0c47800299b0415c78d11730` |
| 0.81.0 | the first with demand on the day after (dataset 4, backup 3), here without a resting shift | `tools/compat/make-fixture.py 0.81.0 backend/src/test/resources/compat` | `ghcr.io/mschabhuettl/dispofold-backend@sha256:7e587e2342a071e1ef253d2e1e07a13108bd75978831579ad772acb5ec0c9f26` |
| 0.83.0 | the current release when the files were made, with both | `tools/compat/make-fixture.py 0.83.0 backend/src/test/resources/compat` | `ghcr.io/mschabhuettl/dispofold-backend@sha256:20f199d94ff97e705e827ce2553f5a588f39462614f7202ba97eb68e609a8aa0` |

Not here: 0.1.0 had no export of the master data, so it left no such file. Dataset version 1 was never written by a
release.

All backups come from the server edition; none from a desktop program, and none holds settings of an extension.

A backup is encrypted under a new random salt, so a second run gives other bytes with the same content. By chance they
can hold letters `scripts/check-repo.sh` looks for; then run the command again.

Two files the test makes itself and that come from no release: a backup of the version after the last one (4) and a
dataset of the version after the last one (5). Both have to be refused and change nothing.
