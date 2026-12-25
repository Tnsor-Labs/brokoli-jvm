from brokoli import Dependency, Pipeline, plugin, sink_file
from brokoli.ir import ir_digest, render_ir


with Pipeline(
    "Report",
    pipeline_id="report",
    enabled=False,
    params={"region": "emea", "day": 20261014, "full": True},
    depends_on=[
        "customers",
        Pipeline("Orders", pipeline_id="orders"),
        Dependency("stock", trigger=True, when_paused=True),
        Dependency("rates", state="completed", within=3600),
    ],
) as pipeline:
    rows = plugin("Read", "source_acme", stream="orders", config={"region": "${param.region}"})
    clean = plugin("Clean", "acme_clean", input=rows)
    sink_file("Save", input=clean, path="/data/report.csv", format="csv")


payload = pipeline.to_json()
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
