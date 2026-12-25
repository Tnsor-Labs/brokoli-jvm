from brokoli import Pipeline, migrate
from brokoli.ir import ir_digest, render_ir

ENDS = {"source_conn_id": "crm", "target_conn_id": "dwh"}

with Pipeline("Copy changes", pipeline_id="copy-changes") as p:
    migrate(
        "New orders",
        **ENDS,
        query="SELECT * FROM orders",
        table="orders",
        mode="upsert",
        key_columns=["id"],
        cursor_column="updated_at",
    )
    migrate(
        "Follow customers",
        **ENDS,
        table="customers",
        cdc=True,
        source_table="public.customers",
        key_columns=["id"],
    )
    migrate(
        "Follow some",
        **ENDS,
        query="SELECT id, total FROM public.orders",
        table="totals",
        mode="upsert",
        cdc=True,
        source_table="public.orders",
        key_columns=["id", "line"],
        route_rejects=False,
    )
    migrate(
        "Mark gone",
        **ENDS,
        query="SELECT * FROM shops",
        table="shops",
        mode="upsert",
        key_columns=["id"],
        create_table=True,
        drift_policy="add",
        delete_policy="soft_delete",
    )
    migrate(
        "Same columns",
        **ENDS,
        query="SELECT * FROM events",
        table="events",
        mode="upsert",
        key_columns=["id"],
        create_table=True,
        cursor_column="id",
        cursor_null_policy="warn",
        drift_policy="ignore",
    )

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
