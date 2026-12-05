from brokoli import Pipeline, sink_api, source_db
from brokoli.ir import ir_digest, render_ir

with Pipeline("Event Push", pipeline_id="event-push") as p:
    events = source_db("Events", query="SELECT * FROM events", conn_id="events_db")
    sink_api(
        "Post",
        input=events,
        url="/events",
        body={"source": "brokoli", "events": "{{rows}}", "meta": {"version": 2, "tags": ["a", None], "live": True}},
        conn_id="events_api",
    )
    sink_api(
        "Bulk",
        input=events,
        url="https://bulk.example.com/load",
        method="PUT",
        body=["{{rows}}"],
        batch_size=500,
    )

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
