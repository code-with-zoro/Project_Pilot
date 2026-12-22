# Project Pilot | A review you can trace back to the code

A developer changes a shared helper. The function looks right in isolation, but which callers depend on its old behavior? By the time a reviewer asks, the developer may already be working on another file.

Project Pilot brings that question into the save-and-review cycle. A VS Code companion shares approved saves with a local workbench. The developer can follow dependencies, compare revisions, open a finding at the relevant line and ask a follow-up with the file already in context. Project documentation can supply supporting references.

## Who benefits?

Students can investigate unfamiliar code one function at a time. Maintainers can inspect the impact of a change before review. Small teams can use their own documentation to explain conventions during onboarding.

## A two-minute demo

1. Save a helper used by two files and show the incoming revision.
2. Open Graph and trace the callers. Change the helper and compare the two versions.
3. Open a completed finding and ask which input could reproduce it. Check the proposed test against the source.
4. Disable sharing, save another edit and verify it stays local.

## Try it

Start with one non-confidential project and one change you understand. Judge the tool by whether it helps you find a caller, reproduce a finding or write a useful regression test. The [setup guide](SETUP.md) starts with one Docker image and a VS Code extension.
