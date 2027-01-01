from brokoli import Pipeline, condition_node, join, sink_file, source_file, task, union
from brokoli.ir import ir_digest, render_ir

with Pipeline("Task ports defaults", pipeline_id="task-ports-defaults") as p:
    payments = source_file("Payments", path="/data/payments.csv")

    @task(name="Split", outputs={"result": list, "refunds": list, "count": int})
    def split(rows): ...

    @task(name="Check")
    def check(count: int): ...

    @task(name="Compare")
    def compare(input, previous): ...

    parts = split(payments)
    parts >> sink_file("Orders", path="/data/orders.csv")
    check(parts["count"])
    compare(payments, previous=parts["result"])
    join("Pair", parts["result"], parts["refunds"], on="id")
    union("Merge", parts["refunds"], parts["result"], parts["refunds"])
    condition_node("Any", "row_count > 0", parts["refunds"]).when(
        sink_file("Refunds", path="/data/refunds.csv")
    )

payload = p.to_json()
for node in payload["nodes"]:
    if "task_bundle" in node["config"]:
        node["config"]["task_bundle"]["digest"] = "sha256:" + "0" * 64
print(render_ir(payload), end="")
print("DIGEST " + ir_digest(payload))
