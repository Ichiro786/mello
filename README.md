# Mello TV private build harness

This repository contains a reviewable patch for Tubio and a manually triggered GitHub Actions workflow, not a public release. The build checks out Tubio at `9d45601c912789c869003fd33ae770594657e635` and applies its documented submodule patches plus `selka-worktree.patch.gz`.

The preview uses the separate debug package `app.tubio.debug`, only `armeabi-v7a`, with the existing Tubio player. The approved redesign is not yet a physical-TV validation. Tubio and its upstream dependencies retain their respective notices and licenses.
