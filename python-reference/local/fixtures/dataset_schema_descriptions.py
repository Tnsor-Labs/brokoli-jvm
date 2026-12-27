from brokoli import Pipeline, dataset_schema, join, source_db, source_file
from brokoli.ir import ir_digest, render_ir

with Pipeline("Described Columns", pipeline_id="described-columns") as p:
    customers = source_file(
        "Customers",
        path="/data/customers.json",
        format="json",
        schema=dataset_schema(
            {
                "id": {"kind": "int64", "description": "The customer's number"},
                "address": {
                    "kind": "record",
                    "fields": [
                        {
                            "name": "city",
                            "type": {"kind": "string", "description": "Its name"},
                            "required": True,
                            "description": "Where the customer is",
                        },
                        {
                            "name": "geo",
                            "type": {
                                "kind": "record",
                                "fields": [{"name": "lat", "type": {"kind": "float64"}, "required": True}],
                                "additional_fields": False,
                            },
                            "required": False,
                        },
                    ],
                    "additional_fields": True,
                    "nullable": True,
                    "description": "As the customer wrote it",
                },
                "labels": {
                    "kind": "map",
                    "keys": "string",
                    "values": {"kind": "array", "items": {"kind": "string", "description": "One label"}},
                },
                "total": {"kind": "decimal", "precision": 18, "scale": 2, "description": ""},
            },
            additional_columns="closed",
        ),
    )
    visits = source_db(
        "Visits",
        query="SELECT id, address FROM visits",
        conn_id="crm",
        schema=dataset_schema(
            {
                "id": {"kind": "int64"},
                "address": {
                    "kind": "record",
                    "fields": [],
                    "additional_fields": True,
                    "description": "Of the shop, \u00e0 la carte",
                },
            }
        ),
    )
    join("Merge", left=customers, right=visits, on="id")

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
