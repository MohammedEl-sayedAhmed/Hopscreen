# Check the car screen on an emulator at GitHub

**Ticket**: #252, for the steps of #240
**Date**: 2026-12-28
**Status**: draft. The first runs decide how the emulator gets the processor's help for virtual machines.

## Context

- The new car screen (#240) needs checks on a real Android system: the pictures of each page, touches, and no break in the video when a page opens. Until now they ran by hand on one laptop, from files that were not in the repository.
- Each run needs about 4 GB of free memory there, and a pull request does not show if the checks still pass.
- GitHub's machines are free for a public repository.
