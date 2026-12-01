Security model: [SECURITY.md](./SECURITY.md)

## Building and testing

JMeter builds with Gradle. Use `./gradlew --quiet ...` to reduce output verbosity.

After modifying Java code, before reporting the change as done (handing
control back to the user), run `./gradlew --quiet classes style` and fix any
reported issues.

JMeter uses Gradle toolchains; JDKs are found locally or auto-provisioned. The
code targets JDK 17. To test under a specific JDK pass build parameters:

- `-PjdkTestVersion=<n>` — JDK to run **tests** with; `0` means "use the current Java"
- `-PjdkTestVendor=<vendor>` / `-PjdkTestImplementation=<impl>` — pin the vendor / VM implementation (jdkTestVersion is enough for most cases)

List every available build parameter with `./gradlew parameters`.

## Diff coverage and mutation testing

The build applies [cribro](https://github.com/cribro-dev/cribro).

After changing the Java or Kotlin sources under `src/main` of a module, run `./gradlew --quiet <project>:test`, where
`<project>` is that module's Gradle project path, such as `:src:core` for `src/core`, and act on the diff coverage
report it prints.
Once the changed lines are covered, run
`./gradlew --quiet <project>:pitestDiff -Pcribro.pitestTargetTests=<test classes>` and act on the mutants it reports;
`test` does not run it.
Mark an uncovered line that is unreachable or not worth a test with `// diff-coverage: ignore -- <reason>`; the
mutation report then lists that line's live mutants apart, so the line needs no mutant marker. Mark a mutant no caller
can observe with `// mutant: equivalent <id> -- <reason>`, where `<id>` is the text in brackets after the mutant in the
`pitestDiff` report, such as `MathMutator#2`.
Before your first measurement in a task, run `./gradlew --quiet cribro`: it prints how to read both reports and how to
write the markers.
