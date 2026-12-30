# Responsibility Driven Testing

Project-wide testing plan for JobKaki. Availability contains the current SOMA matrices; the other responsibility documents remain scaffolds. SOMA rows state desired behavior, not proof that the application or test harness already supports it.

See the [availability implementation review](availability-implementation-review.md) for current evidence and application and harness gaps.

## Responsibilities

- [Availability](availability.md)
- [Correctness](correctness.md)
- [Latency](latency.md)
- [Performance](performance.md)
- [Efficiency](efficiency.md)
- [Change Management](change-management.md)
- [Emergency Response](emergency-response.md)
- [Monitoring](monitoring.md)
- [Security](security.md)

## Workflow

1. Identify responsibilities.
2. Define desired outcomes.
3. Develop SOMA matrices.
4. Establish testing scope.
5. Build the coverage matrix.
6. Design and implement tests.
7. Evaluate and improve.

## SOMA Format

For each scenario, define the **Scenario**, intended **Outcome**, observable **Measurement**, and **Acceptance criteria**. Keep one row per distinct behavioural expectation and assign stable scenario IDs when adding rows.

- **Common:** shared expectations applicable to multiple services independently.
- **Service-specific:** expectations unique to a service, its responsibilities, or its dependencies.
- **Cross-service:** expectations involving interactions or workflows across services.

Do not invent thresholds or duplicate scenarios across categories. Resolve unclear requirements before adding finalized rows. Test scope, coverage mappings, implementation folders, and tooling remain to be determined in their respective workflow steps.
