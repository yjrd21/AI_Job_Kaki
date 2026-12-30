1. Use direct, simple wording. Each cell should be understandable without translating abstract phrases.
2. State the condition being evaluated in the scenario.
3. State the desired behavior in the outcome.
4. Name exactly what is observed in the measurement: states, values, counts, or results.
5. State what the measurements must show in the acceptance criteria. Use clear conditions that can pass or fail.
6. Use multiple acceptance criteria when needed. Number each condition separately.
7. Keep test implementation details for test design. The matrix names the measurement; test design defines how to obtain it.
8. Require meaningful evidence behind measurements. A flag called "ready" is insufficient unless its underlying checks establish readiness.
9. Do not invent thresholds or policies. Agree on unclear requirements before treating them as acceptance criteria. State when a fallback is allowed; cache existence alone does not authorize its use.
10. Keep each scenario, outcome, measurement, and acceptance criterion focused on one responsibility and aligned with its overarching concept. Revise unclear rows, reclassify misplaced rows, and separate rows that mix responsibilities. Use one row per distinct expected outcome and put checks for other responsibilities in their respective documents.
11. Repeat the same scenario when it has multiple expected outcomes, such as successful, ongoing, or failed initialization.
12. Give each row one classification: `+` for successful operation or continued availability, or `−` for failure, unavailability, or error handling. A negative check passes when the expected failure behavior occurs. A measurement being false does not automatically make a check negative.
13. Use terms that correspond to observable evidence, such as process state, readiness state, connection error type, request error type, or message count. Avoid invented labels such as "connection failure state."
14. Name which caller observes the error and which operation failed. A stopped service sends no response; the caller observes a connection error. A caller waiting for an unresponsive dependency observes a timeout.
15. Distinguish unreachable systems, rejected credentials, missing resources, connection timeouts, response timeouts, interrupted responses, and HTTP error responses. Separate their expectations when the required handling differs.
16. Put shared expectations in the common matrix, expectations tied to a service's responsibility or dependency in the service-specific matrix, and interactions or workflows involving multiple services in the cross-service matrix.
17. Make service ownership explicit. Use a Service column for the responsible service and a Services column for cross-service participants. Name dependencies where relevant.
18. Avoid duplicating an expectation across matrices. Place it where its service context and measurements are clearest.
19. Keep measurements and acceptance criteria aligned. Each criterion must specify what a named measurement must show.
20. Keep identifiers traceable as rows expand. Preserve existing IDs when refining rows and use suffixes for additional expectations so they can later map to test cases.
21. Classify by quality, not feature. For example, authentication is a functional area; its scenarios can concern availability, correctness, latency, performance, or security.
22. Keep document introductions focused. Briefly define the responsibility and its overarching concepts. Put writing and review instructions in these guidelines.
23. Separate expectations from evidence. A SOMA row describes desired behavior; it does not establish that the implementation already supports it.
