# TaskFlow
A task-tracking REST API in Java 21 with no external dependencies.

Layers: `ApiServer` (HTTP) -> business rules (status workflow, optimistic locking) -> `TaskRepository`
(thread-safe store with an append-only journal replayed on restart). Requests run on virtual threads.

    ./run.sh test          # unit and integration checks, including 100 concurrent updates
    ./run.sh serve 8080

    curl -X POST localhost:8080/tasks -d 'title=Fix login&assignee=asha'
    curl 'localhost:8080/tasks?status=TODO'
    curl -X PUT localhost:8080/tasks/1 -d 'status=IN_PROGRESS&version=1'
    curl -X DELETE localhost:8080/tasks/1

Limitations: no authentication or database; request bodies are form-encoded; the journal is not fsynced
or compacted; a single server process.
