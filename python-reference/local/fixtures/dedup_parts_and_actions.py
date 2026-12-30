from brokoli import Pipeline, migrate, plugin, sink_db, sink_file
from brokoli.ir import ir_digest, render_ir

with Pipeline("Nightly", pipeline_id="nightly") as p:
    started = plugin("Refresh", "acme_refresh", kind="action", config={"connections": ["acme", "lake"]})
    orders = plugin("Refresh orders", "acme_refresh", input=started, kind="action", config={"conn_id": "acme"})
    sink_db(
        "Load",
        input=orders,
        conn_id="dwh",
        table="orders",
        mode="upsert",
        key_columns=["id"],
        create_table=True,
        dedup_policy="first",
        pool="dwh",
    )
    sink_file(
        "Archive",
        input=orders,
        path="archive/orders.csv",
        conn_id="exports-s3",
        part_size_mb=64,
        retries=1,
    )
    migrate(
        "Copy customers",
        source_conn_id="crm",
        target_conn_id="dwh",
        query="SELECT * FROM customers",
        table="customers",
        mode="upsert",
        key_columns=["id"],
        dedup_policy="fail",
    )

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
