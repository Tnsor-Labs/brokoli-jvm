import datetime

from brokoli import Pipeline, dbt, migrate, notify
from brokoli.ir import ir_digest, render_ir


with Pipeline("Migrate and dbt", pipeline_id="migrate-dbt") as pipeline:
    migrate(
        "Copy events",
        source_conn_id="oltp",
        target_conn_id="dwh",
        query="SELECT * FROM events",
        table="events",
        mode="upsert",
        key_columns=["id", "updated_at"],
        dialect="postgres",
        chunk_size=1000,
        create_table=False,
        retries=2,
        retry_delay=5000,
        timeout=900,
        pool="dwh",
        partition={
            "column": "updated_at",
            "strategy": "date",
            "boundaries": [
                datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc),
                "2026-02-01T00:00:00Z",
                "2026-03-01T00:00:00.000+02:00",
            ],
            "max_parallel": 2,
        },
    )
    migrate(
        "Copy orders",
        source_uri="postgres://oltp:5432/shop",
        target_uri="postgres://dwh:5432/shop",
        query="SELECT * FROM orders",
        table="orders",
        mode="upsert",
        key_columns=["ID"],
        partition={"column": "id", "strategy": "numeric", "boundaries": [0, 1_000_000, 2.5e6]},
    )
    models = dbt(
        "Models",
        command="build",
        project_dir="/app/dbt",
        target="prod",
        select="marts",
        profiles_dir="/app/profiles",
        vars={
            "run_date": "2026-10-14",
            "full_refresh": True,
            "nested": {"b": 2, "a": [1, "x", None]},
            "rate": 0.5,
            "whole": 3.0,
            "big": 1e16,
            "small": 1e-05,
            "city": "Maputo café",
        },
        conn_id="dwh",
        target_schema="analytics",
        output_model="orders",
        retries=1,
        pool="dwh",
    )
    notify("Done", input=models, webhook_url="https://hooks.example.com/dbt")


payload = pipeline.to_json()
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
