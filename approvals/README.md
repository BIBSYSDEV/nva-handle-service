# Approval API

Manages approval records. An approval links a set of named identifiers (for example a REK case number and a DMP
identifier) to a source URI, and gets its own handle pointing back at the approval's URI in the NVA API. Approvals are
stored in DynamoDB; the handle is minted through the [`handle`](../handle/README.md) module.

Base path: `https://api.nva.unit.no/approval` (same shape for `api.test`, `api.sandbox` and `api.dev`).
Specification: [`docs/approvals-openapi.yaml`](../docs/approvals-openapi.yaml).

## Architecture

```mermaid
flowchart TB
    subgraph write["Write (Cognito scope required)"]
        CA["CreateApprovalHandler<br/>POST /"]
        UA["UpdateApprovalHandler<br/>PUT /{approvalId}"]
    end

    subgraph read["Read (open)"]
        FA["FetchApprovalHandler<br/>GET / and GET /{approvalId}"]
        FC["FetchContextHandler<br/>GET /context and GET /context/{version}"]
        FO["FetchOntologyHandler<br/>GET /ontology and GET /ontology/{version}"]
    end

    CA --> SVC["ApprovalServiceImpl"]
    UA --> SVC
    FA --> SVC

    SVC --> REPO["DynamoDbApprovalRepository"]
    SVC --> HDB["HandleDatabase<br/>(module: handle)"]
    HDB --> PG[("PostgreSQL")]
    REPO --> DDB[("DynamoDB<br/>PK0/SK0 + GSI1 + GSI2")]

    classDef ext fill:#f6f6f6,stroke:#999,stroke-dasharray: 4 3
    class PG ext
```

## Domain model

- **`Approval`** — `identifier` (UUID), `namedIdentifiers`, `source` (the source URI) and `handle`. All four are
  mandatory, and the identifier collection cannot be empty.
- **`NamedIdentifier`** — a namespace/value pair, for example `REK` / `123456`, where the JSON field `name` holds the
  namespace. The name/value pair is unique across all approvals: a value must be unique within its namespace, but the
  same value may exist in another namespace. A collision returns `409 Conflict` with `conflictingKeys` in the problem
  response.
  A `name` is the namespace of one identifier space: every value under it refers to the same kind of thing
  from the same issuer, and no value means two different things. A useful test is whether every value could
  be resolved as `<one base URI>/<value>`. If a source issues identifiers for different kinds of things, or
  has several series that can produce the same value, each needs its own name.
- **`Handle`** — a validated handle URI.
- **`IdentifierPolicy` / `IdentifierPolicyService`** — which identifier names a given customer is allowed to use, and
  the `sourceConfigs` for the sources it may register. Create and update reject identifier names and sources outside
  the policy for third-party clients, while the internal backend is allowed everything. The snapshot lambda uses the
  source config to fetch the source (see [Source authentication](#source-authentication)). An unknown customer
  resolves to `IdentifierPolicy.DENY_ALL`.

## Create flow

`ApprovalServiceImpl.create` mints the handle synchronously before the approval is stored, so the approval is complete
by the time the `202` is returned:

```mermaid
sequenceDiagram
    participant C as Client
    participant H as CreateApprovalHandler
    participant S as ApprovalServiceImpl
    participant D as DynamoDB
    participant P as Handle database
    C->>H: POST / {identifiers, source}
    H->>S: create(identifiers, source)
    S->>D: do the identifiers already exist?
    D-->>S: no
    S->>S: approvalId = randomUUID()<br/>approvalUri = {apiHost}/approval/{approvalId}
    S->>P: createHandle(prefix, approvalUri)
    P-->>S: handle
    S->>D: save(approval)
    H-->>C: 202 Accepted<br/>Location + Retry-After
```

`202 Accepted` with `Location` and `Retry-After` is the API contract rather than a description of the current
implementation: it lets the creation become genuinely asynchronous later without breaking clients. Clients should
therefore treat the `Location` URI as eventually available and poll it, but in practice it resolves on the first
attempt.

## End-to-end flow

How an approval registered in an external portal (here REK) travels through NVA. Steps 5 and 6 are **not** served by
this service — they are included to show where the approval ends up:

```mermaid
sequenceDiagram
    actor Researcher
    participant REK as REK portal
    participant AS as Cognito
    participant NVA as Approval API
    actor ThirdParty as Third party

    REK->>AS: 1. Client credentials grant
    AS-->>REK: access_token (JWT, scope third-party/approval-upsert)

    Researcher->>REK: 2. Submit application
    Note over REK: 3. REK processes and approves

    REK->>NVA: 4. POST /approval<br/>Authorization: Bearer <token><br/>{ identifiers, source: <REK URI> }
    activate NVA
    NVA-->>REK: 202 Accepted<br/>Location: /approval/{uuid}<br/>Retry-After: N
    deactivate NVA

    loop Poll Location until 200 OK
        REK->>NVA: GET /approval/{uuid}
        alt Not readable yet
            NVA-->>REK: 404 Not Found
        else Available
            NVA-->>REK: 200 OK { handle, identifiers, source }
        end
    end

    Note over REK: Stores the handle for later use

    rect rgb(235, 245, 255)
        Note over NVA,REK: 5. Planned: NVA harvests RDF data from REK via the source URI
        NVA->>REK: GET <source URI><br/>Accept: application/ld+json
        REK-->>NVA: 200 OK (JSON-LD / RDF, Approvals ontology)
        Note over NVA: Imports and links via the handle<br/>(source is provenance — no liveness guarantee)
    end

    ThirdParty->>NVA: 6. GET /search?project={id} (nva-search-api)
    NVA-->>ThirdParty: publications + approval information
```

Corrections against the current implementation:

- The `handle` field is never `null` in a `200` response — an `Approval` cannot exist without a handle, so the poll
  loop should terminate on `200`, not on a non-null `handle`. Until the record is readable, `GET` returns `404`.
- Step 5 is not implemented here; `source` is stored as provenance and the API serves it as such. The `source` URI is
  dereferenced when a source change is snapshotted, not when an approval is read.
- Step 6 is served by `nva-search-api`, not by this service.
- The auth server in step 1 is the NVA Cognito user pool. Third parties need the scope
  `https://api.nva.unit.no/scopes/third-party/approval-upsert`; internal backends use
  `https://api.nva.unit.no/scopes/backend`.

## Reading approvals

- `FetchApprovalHandler` serves `GET /{approvalId}`. A `400 Bad Request` means `approvalId` is not a UUID; query
  parameters on that path are ignored.
- `SearchApprovalsHandler` serves `GET /`. `?query=` is free text and tolerates typos, so it is not an exact match.
  `?person=`, `?organization=`, `?identifier=` and `?handle=` are, and combine with each other and with `?query=`.
- Content negotiation: `application/json` and `application/ld+json`. With no `Accept` header the response is
  `application/json`, and any other `Accept` gives `406 Not Acceptable`.
- `FetchApprovalSourceHandler` serves `GET /{approvalId}/source` and `GET /{approvalId}/change/{changeId}/source`.
  Both return a stored source document as the source system served it, under the media type recorded with the
  snapshot, with the `ETag`; `If-None-Match` then gives `304 Not Modified`. A `changeId` that
  is unknown, or that names an approval revision, gives `404` rather than the latest document.
- `GET /context` and `GET /ontology` serve the JSON-LD context and the RDF ontology (Turtle) for the API. Both are
  versioned, see [Vocabulary and versioning](#vocabulary-and-versioning).

## Vocabulary and versioning

The approval vocabulary lives in one namespace per environment, used as `@vocab` in the JSON-LD context:

```
https://api.nva.unit.no/approval/ontology#
```

The namespace is dereferenceable: it resolves to the ontology document. JSON field names resolve to terms in this
namespace, and the context only aliases the fields whose term has a different name. The ontology and the JSON-LD context
are versioned independently, and every published version is immutable.

| Resource | Versioning                    | Latest                   | Specific version                   |
| -------- | ----------------------------- | ------------------------ | ---------------------------------- |
| Ontology | Semantic versioning (`1.0.0`) | `GET /approval/ontology` | `GET /approval/ontology/{version}` |
| Context  | Frozen versions (`v1`)        | `GET /approval/context`  | `GET /approval/context/{version}`  |

- **Stable term IRIs.** The namespace contains no version, so `…/ontology#identifiers` means the same in every ontology
  version. A breaking change introduces a new term and marks the old one deprecated instead of changing its meaning.
- **Ontology versions** are declared in the ontology itself with `owl:versionIRI` and `owl:versionInfo`, and the
  namespace with `vann:preferredNamespacePrefix` and `vann:preferredNamespaceUri`. PATCH is for documentation only,
  MINOR for new or deprecated terms, and MAJOR, which removes or changes a term, should never be needed.
- **Context versions** are frozen: any change to a published context, including added terms, is published as a new
  version (`v2`, `v3`, ...). Approval responses always reference a versioned context (`…/context/v1`), so a document
  always expands to the same triples. Because of `@vocab`, a new JSON field named like its ontology term needs no context
  change; only new aliases, type coercions or changed mappings do.
- **Unversioned URIs** always return the latest version, with a `Content-Location` header pointing to the versioned
  resource that was returned. Unknown versions return `404`.
- Current versions: ontology `1.0.0`, context `v1`.

How JSON fields map to the vocabulary in context `v1` (terms relative to the namespace above):

| JSON field    | Ontology term           | Meaning                                     |
| ------------- | ----------------------- | ------------------------------------------- |
| `identifier`  | `#approvalId`           | The approval's UUID (alias)                 |
| `identifiers` | `#identifiers`          | The approval's namespaced identifiers       |
| `name`        | `#namespace`            | Namespace of an identifier, e.g. REK or DMP |
| `value`       | `#value`                | Identifier value, unique within namespace   |
| `source`      | `#source`               | The source URI                              |
| `handle`      | `#handle`               | The handle URI                              |
| `about`       | `schema:about`          | The approval a change list is about         |
| `changes`     | `prov:hadMember`        | The changes on a page of the change list    |
| `next`        | `#next`                 | The next page of the change list            |
| `sameAs`      | `schema:sameAs`         | Other URIs of the approval, e.g. the handle |
| `mediaType`   | `schema:encodingFormat` | Media type of a source snapshot's content   |

## Persistence

A single DynamoDB table with `PK0`/`SK0` plus two global secondary indexes (`GSI1`, `GSI2`), giving lookup by handle and
by named identifier in addition to lookup by approval id. Point-in-time recovery is enabled and the table is tagged for
backup.

Every create and update of an approval also writes an immutable `ApprovalRevision` in the same `TransactWriteItems` as
the approval item, so a failed revision write rolls back the approval write. An update that changes nothing writes no
revision. Since an approval holds at most 20 identifiers (see [Validation](#validation)), a create writes at most 23
items and an update at most 42, so every write fits in one transaction.

| Item               | `PK0`             | `SK0`                 | `PK1`/`PK2` |
| ------------------ | ----------------- | --------------------- | ----------- |
| `ApprovalRevision` | `Approval:<uuid>` | `Change:<identifier>` | not set     |

- `identifier` is a `SortableIdentifier` from nva-commons (`<epoch millis as 12 hex digits>-<random uuid>`,
  e.g. `01a0f1cfea4b-3f2a…`), so it sorts by time as a string. Source snapshots use the same identifier type, so all
  `Change:` items for an approval sort together. A snapshot carries the `createdDate` it was taken at, served as
  `generatedAtTime`.
- The item is an envelope with a few stable attributes: `identifier`, `approvalIdentifier`,
  `customerIdentifier`, `createdDate`, `activity` (`CreateApproval` / `UpdateApproval`), `schemaVersion` and
  `contentType`.
- The content is stored as-is in `body`: a JSON string with the approval image (`identifiers`, `source`, `handle`,
  `context`, `ontology`) in the format given by `schemaVersion`. History is never migrated; a new format gets a new
  `schemaVersion` and its own reader, while old revisions keep being read with the version they were written with.
- `context` and `ontology` are stored as relative URIs (`approval/context`, `approval/ontology`), never with the API
  host, since the host differs per environment. Resolve them against `API_HOST` when reading.
- `ChangeRepository.listChangesByApproval` lists all changes of an approval (revisions and source snapshots) newest
  first with a query on `PK0 = Approval:<uuid>` and `SK0 begins_with Change:`, a page at a time. The next page starts
  after the last change of the previous one (`ChangeList.next()`). The list carries the approval it belongs to, so
  the `ChangeHistory` response can say which approval (`about`, with `id` and `handle`) the changes are about.

## Endpoints

| Method | Path                                     | OperationId          | Scope                                                                             | Success | Description                                                    |
| ------ | ---------------------------------------- | -------------------- | --------------------------------------------------------------------------------- | ------- | -------------------------------------------------------------- |
| POST   | `/`                                      | `createApproval`     | `…/scopes/third-party/approval-upsert` or `…/scopes/backend`                      | `202`   | Create an approval with identifiers and a source URI           |
| GET    | `/`                                      | `getApprovalByQuery` | open                                                                              | `200`   | Look up an approval by `?handle=` or `?name=`&`?value=`        |
| GET    | `/{approvalId}`                          | `getApprovalById`    | open                                                                              | `200`   | Fetch an approval by id (json or ld+json)                      |
| GET    | `/{approvalId}/change`                   | `getApprovalChanges` | `…/scopes/third-party/approval-upsert` or `…/scopes/backend`                      | `200`   | Changes of an approval, newest first, `?cursor=` from `next`   |
| GET    | `/{approvalId}/change/{changeId}`        | `getChange`          | `…/scopes/third-party/approval-upsert` or `…/scopes/backend`                      | `200`   | One change of an approval (json or ld+json)                    |
| PUT    | `/{approvalId}`                          | `updateApproval`     | `…/scopes/third-party/approval-upsert` or `…/scopes/backend`                      | `202`   | Replace the identifiers on an approval                         |
| GET    | `/{approvalId}/source`                   | `getApprovalSource`  | `…/scopes/third-party/approval-upsert`, `…/scopes/backend` or `…/scopes/frontend` | `200`   | Latest source document of an approval, as the source served it |
| GET    | `/{approvalId}/change/{changeId}/source` | `getChangeSource`    | `…/scopes/third-party/approval-upsert`, `…/scopes/backend` or `…/scopes/frontend` | `200`   | Source document recorded with one change                       |
| GET    | `/context`                               | `getContext`         | open                                                                              | `200`   | Current JSON-LD context                                        |
| GET    | `/context/{version}`                     | `getContextVersion`  | open                                                                              | `200`   | JSON-LD context version (`v1`)                                 |
| GET    | `/ontology`                              | `getOntology`        | open                                                                              | `200`   | Latest RDF ontology (Turtle)                                   |
| GET    | `/ontology/{version}`                    | `getOntologyVersion` | open                                                                              | `200`   | RDF ontology version (`1.0.0`)                                 |

Error codes: `400` (invalid request, with `errors`), `401` (missing or invalid token), `403` (missing scope), `404`,
`409` (identifier already in use, with `conflictingKeys`), `502`.

## Validation

Requests are validated in the Lambda with Jakarta Bean Validation annotations on the request records, with Apache BVal
as provider. The limits live as constants in `RequestConstraints`. API Gateway body validation is turned off
(`no_validation`) for `POST /`, `PUT /{approvalId}` and `POST /events`, so every invalid request gets the same problem
response.

| Field                | Rule                                                                 |
| -------------------- | -------------------------------------------------------------------- |
| `identifiers`        | mandatory, 1 to 20 identifiers, no two with the same name and value  |
| identifier `name`    | mandatory, at most 100 characters, only letters, digits, `-` and `_` |
| identifier `value`   | mandatory, at most 900 bytes when encoded as UTF-8                   |
| `source`             | mandatory, at most 1024 characters                                   |
| `handle` / `subject` | a handle URI of at most 1024 characters                              |
| `time` (events)      | mandatory                                                            |
| `?person=`           | a person identifier, or the person uri holding it                    |
| `?organization=`     | an organization identifier, or the organization uri holding it       |
| `?identifier=`       | an identifier namespace and value separated by a colon               |
| `?handle=`           | a handle identifier, or the handle uri holding it                    |
| `{approvalId}`       | a UUID, and not combined with query parameters                       |

Names are compared ignoring case and surrounding whitespace when looking for duplicates, values are compared exactly.

A `400` lists every broken rule in `errors`, sorted by pointer and then detail, so a field that breaks two rules
has two entries. The pointer is a JSON pointer into the request body, or the parameter name for query and path
parameters. A missing body has no field to point to, so it returns only `detail`:

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "/identifiers/3/value: Must be at most 900 bytes long in UTF-8; /source: Is mandatory",
  "errors": [
    {
      "detail": "Must be at most 900 bytes long in UTF-8",
      "pointer": "/identifiers/3/value"
    },
    { "detail": "Is mandatory", "pointer": "/source" }
  ]
}
```

Query parameters on `GET /` must be URL-encoded, and combine freely:

```
GET /approval?query=diabetes
GET /approval?identifier=REK%3A123456
GET /approval?person=12345&organization=1972.0.0.0
GET /approval?handle=11250.1%2F12345
```

Request body for `POST /`:

```json
{
  "type": "Approval",
  "identifiers": [
    { "type": "Identifier", "name": "REK", "value": "123456" },
    { "type": "Identifier", "name": "DMP", "value": "dmp-456" }
  ],
  "source": "https://example.com/source/12345"
}
```

`PUT /{approvalId}` takes the same structure, but with `identifiers` only.

Response body:

```json
{
  "@context": "https://api.nva.unit.no/approval/context/v1",
  "type": "Approval",
  "id": "https://api.nva.unit.no/approval/6ff5f1b5-97c1-40f0-86ad-2cbd9006eee2",
  "identifier": "6ff5f1b5-97c1-40f0-86ad-2cbd9006eee2",
  "identifiers": [{ "type": "Identifier", "name": "REK", "value": "123456" }],
  "source": "https://example.com/source/12345",
  "handle": "https://hdl.handle.net/11250.1/98765"
}
```

## Configuration

Environment variables, set in [`template.yaml`](../template.yaml):

| Variable                      | Used by               | Description                                                                   |
| ----------------------------- | --------------------- | ----------------------------------------------------------------------------- |
| `TABLE`                       | all                   | DynamoDB table name                                                           |
| `API_HOST`                    | all                   | API domain, used to build approval URIs                                       |
| `HANDLE_PREFIX`               | create, update, fetch | Handle prefix — `20.500.14886` in production, otherwise `11250.1`             |
| `HANDLE_BASE_URI`             | create, update, fetch | Host part of handle URIs (`https://hdl.handle.net`)                           |
| `HANDLE_DATABASE_SECRET_NAME` | create, update, fetch | Secrets Manager secret holding Handle database credentials (`HandleDatabase`) |
| `APPROVAL_CREDENTIALS`        | snapshot              | Secret holding the credentials of all sources, by key (`ApprovalCredentials`) |
| `COGNITO_AUTHORIZER_URLS`     | all                   | Cognito issuers                                                               |
| `ALLOWED_ORIGIN`              | all                   | CORS                                                                          |

`CreateApprovalFunction` and `UpdateApprovalFunction` run inside the VPC with a static IP because they reach the Handle
database; `FetchApprovalFunction`, `FetchContextFunction` and `FetchOntologyFunction` do not.

## Source authentication

The snapshot lambda fetches each source with the `sourceConfig` of the customer's identifier policy whose `baseUri` is a
prefix of the source URI. The policy is stored in the DynamoDB table as one item per customer, with
`PK0 = Customer:<customer identifier>` and `SK0 = IdentifierPolicy`. There is no endpoint for it, so add source configs
by editing the item:

```json
"sourceConfigs": [
  { "baseUri": "https://open.example.org/", "authentication": { "type": "NoAuthentication" } },
  { "baseUri": "https://dmp.example.org/", "authentication": { "type": "OAuth2ClientCredentials", "key": "dmp" } },
  { "baseUri": "https://rek.example.org/", "authentication": { "type": "BearerToken", "key": "rek" } }
]
```

`key` points to an entry in the `ApprovalCredentials` secret, and the entry type must match the authentication type:

```json
{
  "credentials": {
    "dmp": {
      "type": "OAuth2Credentials",
      "clientId": "...",
      "clientSecret": "...",
      "accessTokenUrl": "https://auth.example.org/token",
      "scope": "..."
    },
    "rek": { "type": "BearerTokenCredentials", "token": "..." }
  }
}
```

- `OAuth2ClientCredentials` requests an access token with the client credentials and reuses it until shortly before it
  expires. `BearerToken` sends the stored long-lived token as it is.
- The secret holds the credentials of all sources, so read it, add the entry and write the whole secret back.
- Add the secret entry before the source config. A missing entry fails the snapshot with a clear error.
- The secret is read on first use and cached. It is read again after an authenticated source answers 401/403 or when
  credentials are missing or rejected, so rotated or added credentials are picked up on the next SQS retry without a
  cold start.
- Whitespace around a bearer token is stripped. A token with control characters inside it is rejected.

## Module layout

```
src/main/
├── java/no/sikt/nva/approvals/
│   ├── domain/        # Approval, NamedIdentifier, Handle, IdentifierPolicy, ApprovalService(+Impl)
│   ├── persistence/   # ApprovalRepository, DynamoDbApprovalRepository, DAOs, query objects
│   ├── rest/          # Create/Update/Fetch handlers, request and response models
│   ├── source/        # SourceClient, OAuth2TokenService and source credentials
│   ├── validation/    # RequestValidator, RequestConstraints and custom constraints
│   └── utils/         # RequestUtils, ValidationUtils
└── resources/         # JSON-LD context, index mappings and frames, ontology
```
