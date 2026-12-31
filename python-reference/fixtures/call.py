from brokoli import Pipeline, call, sink_file
from brokoli.ir import ir_digest, render_ir


with Pipeline(
    "Nightly", pipeline_id="nightly", on_node_failure="https://hooks.example/node"
) as pipeline:
    result = call(
        "Orders",
        "load-orders",
        params={"day": "${run.date}", "batch": 20261014, "full": True},
        retries=2,
        retry_delay=5000,
    )
    sink_file(
        "Seed",
        input=result,
        path="/data/seed.sql",
        format="sql",
        table="runs",
        dialect="postgres",
        create_table=True,
        batch_size=50,
    )


payload = pipeline.to_json()
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
