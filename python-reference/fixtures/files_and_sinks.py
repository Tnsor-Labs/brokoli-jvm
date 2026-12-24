from brokoli import Map, Pipeline, sink_api, sink_db, sink_file, source_file
from brokoli.ir import ir_digest, render_ir


with Pipeline("Files and sinks", pipeline_id="files-and-sinks") as pipeline:
    orders = source_file(
        "Orders",
        path="inbound/orders_*.csv",
        conn_id="partner",
        pick="newest",
        after_read={"move_to": "archive/"},
    )
    sink_file(
        "Per day",
        input=orders,
        path="orders/${item.region}/${item.day}.csv",
        map=Map(over=orders, group_by=["region", "day"], max_parallel=8),
    )
    sink_api("Per region", input=orders, url="https://api.example.com/${item.region}", map=Map(over=orders, group_by="region"))
    sink_db("Upsert", input=orders, table="orders", conn_id="db", mode="upsert", key_columns=["id"], map=Map(over=orders, key="id"))


payload = pipeline.to_json()
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
