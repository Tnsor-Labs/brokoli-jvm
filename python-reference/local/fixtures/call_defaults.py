from brokoli import Pipeline, call, code, sink_file
from brokoli.ir import ir_digest, render_ir

with Pipeline("Load Regions") as regions:
    code("Start", script="output_data = rows")

with Pipeline(
    "Nightly",
    pipeline_id="nightly",
    on_failure="https://hooks.example/run",
    on_node_failure={
        "type": "slack",
        "url": "https://hooks.slack.example/x",
        "enabled": False,
        "extra": {"channel": "#etl"},
    },
) as p:
    first = call("Regions", regions)
    second = call(
        "Orders",
        "load-orders",
        params={
            "note": 'a "b" é',
            "empty": "",
            "none": None,
            "off": False,
            "rate": 0.5,
            "whole": 3.0,
            "big": 1180591620717411303424,
            "days": [1, "x", None, {"a": "é", "b": [True, 1e-05]}],
            "nested": {},
        },
    )
    first >> second
    call("Clean up", "clean-up", params={})
    report = call("Report", "build-report", node_key="report")
    (first | second) >> report
    sink_file("Runs", input=report, path="/data/runs.sql", format="sql")
    sink_file("Plain", input=report, path="/data/plain.sql", format="sql", create_table=False)

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
