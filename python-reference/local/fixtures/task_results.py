from brokoli import Pipeline, source_file, task
from brokoli.ir import ir_digest, render_ir

with Pipeline("Task results", pipeline_id="task-results") as p:
    payments = source_file("Payments", path="/data/payments.csv")

    @task(name="Export", node="task")
    def export(rows) -> bytes: ...

    @task(name="Total", node="task")
    def total(rows) -> int: ...

    @task(name="Label", node="task")
    def label(rows) -> str: ...

    @task(name="Where", node="task")
    def where(file): ...

    @task(name="Check", node="task")
    def check(count: int): ...

    where(export(payments))
    check(total(payments))
    label(payments)

payload = p.to_json()
for node in payload["nodes"]:
    if "task_bundle" in node["config"]:
        node["config"]["task_bundle"]["digest"] = "sha256:" + "0" * 64
print(render_ir(payload), end="")
print("DIGEST " + ir_digest(payload))
