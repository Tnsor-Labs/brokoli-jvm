from datetime import timedelta

from brokoli import Dependency, Pipeline, plugin, source_file
from brokoli.ir import ir_digest, render_ir

with Pipeline(
    "Shop Report",
    params={"none": None, "note": "é", "days": [1, "x"], "rate": 0.5, "empty": ""},
    depends_on=[
        Dependency("stock"),
        Pipeline("Load Regions"),
        Dependency(Pipeline("Load Rates"), trigger=True),
        "customers",
        Dependency("audit", state="failed", within=timedelta(days=1)),
        Dependency("cleanup", state="completed", trigger=True),
    ],
) as p:
    events = plugin("Events", "acme_events", kind="source", stream="events", node_key="events")
    clean = plugin("Clean", "acme_clean", config={"rules": [{"max": 10, "min": None}], "strict": False})
    events >> clean
    plugin("Save", "sink_acme", input=clean, stream="copy", config={"stream": "other"})
    source_file("Read", path="/in.csv") >> plugin("Save", "sink_acme", stream="files")

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
