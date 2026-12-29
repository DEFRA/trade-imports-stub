# trade-imports-stub

This is a stub service to mock out responses from third party integrations for the Trade Imports project.
Locally, it is set-up to run on port 8087.

It is also available on the shared cdp environments if needed at the usual urls.


### Latency profiles

This stub stands in for two integrations that `trade-imports-reference-data` calls, and gives each its own latency profile:

| Integration | Stands in for | Paths |
|---|---|---|
| `trade-token` | The Trade Platform OAuth token endpoint, called before MDM | `POST /tenant/oauth2/v2.0/token` |
| `mdm` | MDM reference data through APIM | `GET /mdm/geo/countries`, `GET /mdm/trade/bcp/poes`, `GET /mdm/trade/product/search`, `GET /mdm/trade/product/commodities`, `GET /mdm/trade/product/commodities/{code}/species` |

Each profile is one of:

- `zero-delay`: adds no delay. This is the default, so local runs, the E2E suites and the pull-request smoke run stay as fast as ever.
- `sla`: delays each answer by a draw from a lognormal distribution fitted to the integration's targets. The median is matched exactly and the tail is the least-squares fit to p95 and p99 in log space. The interim targets are p50 100 ms, p95 400 ms and p99 1,000 ms, which fit to p95 470 ms and p99 892 ms. They are interim and unagreed until section 9.5 of the volumetrics page agrees them.

The profile is chosen when the container starts, so one image serves every environment. Set `STUB_LATENCY_PROFILE` for every integration, or `STUB_LATENCY_TRADE_TOKEN_PROFILE` or `STUB_LATENCY_MDM_PROFILE` for one. The targets are overridable as `STUB_LATENCY_<TRADE_TOKEN|MDM>_P50_MS`, `_P95_MS` and `_P99_MS` (defaults 100, 400 and 1000). CDP perf-test sets `STUB_LATENCY_PROFILE=sla` in cdp-app-config; that change is made by a person, not by this repo.

`GET /latency-profiles` reports, for each integration: `integration`, `interface`, `owner`, `serviceLevelSource`, `agreed`, `lastConformed`, `profile`, `slaTargets`, `fitted`, `targets` (the targets the running profile aims for, zero for `zero-delay`) and `answered` (`count`, `peakPerSecond`, `p50Ms`, `p95Ms`, `p99Ms`). `answered` is measured from the stub receiving a request to its response being ready. `peakPerSecond` is the most calls the instance answered within one wall-clock second since it started or was last cleared: the load the integration carried, which the performance tests judge against the stub's measured ceiling. `count` is every answer since the stub started or the last clear, and the percentiles are over a random sample of up to 10,000 of them, on the instance that answers the read. `DELETE /latency-profiles/answered` forgets every integration's answers and returns 204, so a run's report covers only that run. `lastConformed` is empty until the conformance run sets it.

The metadata is set when the container starts, like the profile:

| Variable | Purpose | Default |
|---|---|---|
| `STUB_LATENCY_TRADE_TOKEN_AGREED` | Whether the token endpoint's targets are agreed | `false` |
| `STUB_LATENCY_TRADE_TOKEN_LAST_CONFORMED` | Date the token endpoint's profile was last conformed, `YYYY-MM-DD` | unset |
| `STUB_LATENCY_MDM_AGREED` | Whether MDM's targets are agreed | `false` |
| `STUB_LATENCY_MDM_LAST_CONFORMED` | Date MDM's profile was last conformed, `YYYY-MM-DD` | unset |

### Fault injection

The same two integrations can be made to fail, so the resilience runs in `trade-imports-performance-tests` can show how `trade-imports-reference-data` copes. A fault is switched on and off while the stub runs, with no rebuild or restart.

| Integration | Paths a fault can apply to |
|---|---|
| `trade-token` | `POST /tenant/oauth2/v2.0/token` |
| `mdm` | `GET /mdm/geo/countries`, `GET /mdm/trade/bcp/poes`, `GET /mdm/trade/product/search`, `GET /mdm/trade/product/commodities`, `GET /mdm/trade/product/commodities/*/species` |

A `*` in a path stands for one path segment, so `/mdm/trade/product/commodities/*/species` covers the species path for every commodity code. A fault's `paths` names a path as this table writes it.

There are five kinds of fault, and an integration has one active fault at a time:

| Kind | What a faulted request gets |
|---|---|
| `slow` | Waits `delayMs`, then is answered normally. |
| `hang` | Is held for `delayMs`, far longer than any caller should wait, then the connection is dropped with no answer. |
| `reset` | The connection is dropped at once, with no complete answer. |
| `throttle` | Answers 429 with a `Retry-After` of `retryAfterSeconds` seconds. The real handler does not run. |
| `error` | Answers `status` (500 to 599, default 503). The real handler does not run. |

A connection is dropped by answering 200 with a `Content-Length` of 1,024 bytes, sending 17 bytes and closing the connection, so the client reads a premature end of body.

A fault applies to each request on its paths with probability `rate` (0 to 1). `paths` limits it to some of the integration's paths, and omitting it means all of them. Only those paths are ever faulted: never `/faults`, `/latency-profiles`, `/health` or the other simulators. A fault applies after the latency profile, so the latency the stub answered with includes the fault's time.

- `PUT /faults/{integration}` switches a fault on, replacing any active one, and answers 200 with that integration's report. The body is `{"kind":"error","rate":0.5,"status":503,"expiresInSeconds":150}`. `rate` (0.0 to 1.0) is required alongside `kind` and `expiresInSeconds`, and a body without it answers 400. `delayMs` is required for `slow` and `hang`. `expiresInSeconds` (1 to 86,400) is required: every fault expires by itself, so a run that dies cannot leave the stub broken. An unknown integration is 404, and an invalid body or a path outside the integration is 400.
- `DELETE /faults/{integration}` switches one integration's fault off and answers 204. `DELETE /faults` does the same for every integration. The counters are kept.
- `GET /faults` reports `stub` and, for each integration, `integration`, `paths`, `fault` (null when none is on, otherwise `kind`, `rate`, `delayMs`, `status`, `retryAfterSeconds`, `paths` and `expiresAt`), `requests` (every request to its paths since the stub started) and `injected` (faults injected since the stub started, counted for each of `slow`, `hang`, `reset`, `throttle` and `error`). The counters are never reset, so a reader works in differences between two readings.

Behind a load balancer a fault reaches only the instance that answered the `PUT`, so run one stub instance when you inject faults; the `injected` count against `requests` shows any shortfall. The Defra ID stub serves the same contract for `defra-id`.

### Federated-credential simulators

The stub simulates AWS STS, Entra and the address lookup gateway for the address lookup in `trade-imports-ins-backend`.

- The STS simulator answers on its own port, `sts-simulator.port` (default 8098), because the AWS SDK posts `GetWebIdentityToken` to the root path of the endpoint override and so cannot share a sub-path on the main port.
- `address-lookup-simulator.expected-audience` must match the `Scope` that ins-backend requests once `/.default` is stripped, `api://` prefix included. The gateway in dev rejects the bare GUID, so the simulator does too.
- The `local` profile sets the STS issuer to `localhost`, for an ins-backend running outside the stack.
- Integration tests set `sts-simulator.port` to 0. Random-port tests randomise only `server.port`, and a fixed simulator port would clash across the integration tests that share the profile.

### Configuration notes

- The `local` profile turns on DevTools restart on `.reloadtrigger`, which `docker/dev-run.sh` touches once per compile, so the context restarts once per build and not part-way through one.
- When `HTTP_PROXY` is set to `http://host:port`, the `RestClient` and `RestTemplate` beans send every outbound HTTP and HTTPS call through it, as CDP requires for egress; without it, calls go direct. `ProxyConfig` sets the proxy on each client builder and leaves the JVM-wide proxy settings alone. A value that is not `http://host:port` fails startup, naming the value with its credentials masked and without the parse exception, whose message repeats the URL. `OutboundThroughCdpProxyIT` proves an HTTPS call reaches a Squid proxy as a `CONNECT`.
- `GlobalExceptionHandler` answers only application exceptions. Spring's own exceptions, such as a 404 for an unknown path, keep Spring's answers.

### Pull request checks

- `Run Pull Request Checks` builds and runs every unit and integration test. The tests write their log lines to `target/ecs-logs`, and the same job then fails when CDP's log pipeline would drop a field from a line or reject it. The check lives in `.github/scripts`.
- SonarCloud has no project for this repo yet, so no workflow runs a Sonar analysis. Once the project exists, add the analysis the other Java services run to `Run Pull Request Checks` and to `publish.yml`.

### MDM countries and border control posts

`GET /mdm/geo/countries` answers the country records saved from MDM in `src/main/resources/responses/countriesResponse.json`, whole. `blocks` keeps the records that carry that block whatever `includeCountry` says, as MDM does. The saved records hold the membership of `GBNAG_SPS_EX` only, so any other block answers an empty list.

`GET /mdm/trade/bcp/poes` answers MDM's port records saved in `portsOfEntryResponse.json`, whole and in MDM's order.

### MDM product search

`GET /mdm/trade/product/search` and `GET /mdm/trade/product/commodities/{code}/species` answer responses saved from MDM in TST, kept in `src/main/resources/responses/mdmProductSearchResponses.json` (by search term) and `mdmProductSpeciesResponses.json` (by commodity code, one body per page). A term that wasn't saved finds nothing, and an unknown code answers an empty page. A search holds only page 0 of each saved term, so page 1 onwards answers an empty `content` array with the saved `totalElements` and `totalPages`. A `q` shorter than 2 characters answers 400 with `{"error":"q must be at least 2 characters"}`.
`GET /mdm/trade/product/commodities?codes=…` answers the saved commodity for each known code in the comma-separated list, in the order asked, from `mdmProductCommoditiesResponses.json`; an unknown code is left out. The saved file holds TST's answers as returned. TST sets `isGerminal` to `true` on the germinal codes `05111000` and `05119985` and to `false` on every other code, so `trade-imports-reference-data` filters out the same germinal codes against the stub as against TST.

### About the licence

The Open Government Licence (OGL) was developed by the Controller of Her Majesty's Stationery Office (HMSO) to enable
information providers in the public sector to license the use and re-use of their information under a common open
licence.

It is designed to encourage use and re-use of information freely and flexibly, with only a few conditions.
