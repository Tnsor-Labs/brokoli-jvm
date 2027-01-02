from brokoli import Pipeline, source_file, task
from brokoli.ir import ir_digest, render_ir


def files(**items):
    return {
        "kind": "collection",
        "items": {"kind": "artifact", **items},
        "ordered": False,
        "item_key": {"kind": "string"},
    }


ROWS = {"kind": "dataset", "row": {"kind": "unknown"}}
COUNT = {"kind": "scalar", "type": {"kind": "int64"}}


def interface(inputs, outputs):
    return {
        "contract": "brokoli.task-interface/v1",
        "inputs": {name: {"value": value} for name, value in inputs.items()},
        "outputs": {name: {"value": value} for name, value in outputs.items()},
    }


with Pipeline("Task files", pipeline_id="task-files") as p:
    payments = source_file("Payments", path="/data/payments.csv")

    @task(
        name="Pages",
        node="task",
        interface=interface({"input": ROWS}, {"result": files(media_types=["text/csv"])}),
    )
    def pages(rows): ...

    @task(name="Parts", node="task", outputs={"receipts": files(), "count": int})
    def parts(rows): ...

    @task(name="Album", node="task", interface=interface({"input": files()}, {"result": ROWS}))
    def album(pages): ...

    @task(
        name="Check",
        node="task",
        interface=interface({"receipts": files(), "count": COUNT}, {"result": ROWS}),
    )
    def check(receipts, count): ...

    album(pages(payments))
    split = parts(payments)
    check(split["receipts"], split["count"])

payload = p.to_json()
for node in payload["nodes"]:
    if "task_bundle" in node["config"]:
        node["config"]["task_bundle"]["digest"] = "sha256:" + "0" * 64
print(render_ir(payload), end="")
print("DIGEST " + ir_digest(payload))
