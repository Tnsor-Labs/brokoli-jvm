from brokoli import Pipeline, migrate
from brokoli.ir import ir_digest, render_ir


with Pipeline("Copy changes", pipeline_id="copy-changes") as pipeline:
    migrate(
        "New orders",
        source_conn_id="crm",
        target_conn_id="dwh",
        query="SELECT * FROM orders",
        table="orders",
        mode="upsert",
        key_columns=["id"],
        create_table=True,
        cursor_column="updated_at",
        cursor_null_policy="stop",
        drift_policy="fail",
        route_rejects=True,
        dedup_policy="latest",
    )
    migrate(
        "Follow customers",
        source_conn_id="crm",
        target_conn_id="dwh",
        table="customers",
        key_columns=["id"],
        cdc=True,
        source_table="public.customers",
        cdc_max_batch=500,
        delete_policy="soft_delete",
    )


payload = pipeline.to_json()
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
