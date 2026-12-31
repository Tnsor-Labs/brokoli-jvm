"""Tasks with several outputs and inputs. The code of a bundle is Python here
and TypeScript there, so its digest is not compared."""

from dataclasses import dataclass
from typing import Optional

from brokoli import Pipeline, sink_file, source_file, task
from brokoli.ir import ir_digest, render_ir


@dataclass
class Order:
    id: int
    amount: Optional[float]


with Pipeline("Task ports", pipeline_id="task-ports") as pipeline:
    payments = source_file("Payments", path="/data/payments.csv")

    @task(
        name="Split",
        retries=2,
        outputs={
            "result": list[Order],
            "refunds": list,
            "rejected": Optional[list],
            "archive": bytes,
            "count": int,
        },
    )
    def split(rows): ...

    @task(name="Report")
    def report(paid, returned, count: int, file, limit: int = 5): ...

    @task(name="Count", node="task")
    def count(rows): ...

    parts = split(payments)
    report(paid=parts["result"], returned=parts["refunds"], count=parts["count"], file=parts["archive"])
    count(parts["rejected"])
    parts["refunds"] >> sink_file("Refunds", path="/data/refunds.csv", format="csv")

payload = pipeline.to_json()
for node in payload["nodes"]:
    if "task_bundle" in node["config"]:
        node["config"]["task_bundle"]["digest"] = "sha256:" + "0" * 64
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
