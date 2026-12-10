"""タスク管理HTTP API: API Gateway HTTP API (payload format 2.0) 用。

前提:
- 全4ルートでCognito JWTオーソライザー + openidスコープを必須にする。
- API Gatewayで検証済みのアクセストークンのsubをユーザー識別に使う。
- Lambda関数URLは作成しない。イベント本文にユーザーIDを指定させない。
"""
import base64
import binascii
import json
import logging
import os
import re
import uuid
from datetime import date, datetime, timezone

import boto3
from boto3.dynamodb.conditions import Key
from botocore.exceptions import ClientError

logger = logging.getLogger(__name__)
logger.setLevel(logging.INFO)

table = boto3.resource("dynamodb").Table(os.environ["TABLE_NAME"])
ALLOWED_FIELDS = {"title", "description", "status", "priority", "dueDate"}


def response(status_code, data=None):
    return {
        "statusCode": status_code,
        "headers": {
            "content-type": "application/json; charset=utf-8",
            "cache-control": "no-store",
        },
        "body": "" if status_code == 204 else json.dumps(data, ensure_ascii=False),
    }


def error(status_code, message):
    return response(status_code, {"message": message})


def now_iso():
    return datetime.now(timezone.utc).isoformat()


def public_task(item):
    # 内部キーをWebアプリに渡さない。
    return {key: value for key, value in item.items() if key not in ("PK", "SK")}


def read_body(event):
    raw = event.get("body")
    if not isinstance(raw, str) or not raw:
        raise ValueError("JSON body is required")
    if len(raw.encode("utf-8")) > 65536:
        raise ValueError("Request body is too large")
    if event.get("isBase64Encoded"):
        try:
            raw = base64.b64decode(raw, validate=True).decode("utf-8")
        except (ValueError, UnicodeError, binascii.Error) as exc:
            raise ValueError("Invalid request encoding") from exc
    try:
        data = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise ValueError("Invalid JSON") from exc
    if not isinstance(data, dict):
        raise ValueError("JSON body must be an object")
    return data


def validated_fields(data, creating=False):
    if not data or set(data) - ALLOWED_FIELDS:
        raise ValueError("Unsupported or missing task fields")
    if creating and "title" not in data:
        raise ValueError("title is required")

    result = {}
    if "title" in data:
        title = data["title"]
        if not isinstance(title, str) or not (1 <= len(title.strip()) <= 100):
            raise ValueError("title must contain 1-100 characters")
        result["title"] = title.strip()

    if "description" in data:
        description = data["description"]
        if not isinstance(description, str) or len(description) > 1000:
            raise ValueError("description must be 1000 characters or fewer")
        result["description"] = description

    if "status" in data:
        if data["status"] not in ("todo", "done"):
            raise ValueError("status must be todo or done")
        result["status"] = data["status"]

    if "priority" in data:
        if data["priority"] not in ("high", "medium", "low"):
            raise ValueError("priority must be high, medium or low")
        result["priority"] = data["priority"]

    if "dueDate" in data:
        due_date = data["dueDate"]
        if not isinstance(due_date, str) or not re.fullmatch(r"\d{4}-\d{2}-\d{2}", due_date):
            raise ValueError("dueDate must use YYYY-MM-DD")
        try:
            date.fromisoformat(due_date)
        except ValueError as exc:
            raise ValueError("dueDate is not a valid date") from exc
        result["dueDate"] = due_date

    return result


def task_key(pk, task_id):
    try:
        normalized = str(uuid.UUID(task_id))
    except (TypeError, ValueError, AttributeError):
        return None
    return {"PK": pk, "SK": f"TASK#{normalized}"}


def lambda_handler(event, context):
    # ここに届くJWTクレームはAPI Gatewayで検証済みであることが前提。
    # Lambdaコンソールのテストイベントではクレームを擬似入力できるため、
    # それ自体はJWTの署名検証テストにならない。
    claims = (
        (event.get("requestContext") or {})
        .get("authorizer", {})
        .get("jwt", {})
        .get("claims", {})
    )
    if not isinstance(claims, dict) or claims.get("token_use") != "access" or not claims.get("sub"):
        return error(401, "Unauthorized")

    if "openid" not in str(claims.get("scope", "")).split():
        return error(403, "Forbidden")

    pk = f"USER#{claims['sub']}"
    route_key = event.get("routeKey")

    try:
        if route_key == "GET /tasks":
            items = []
            args = {"KeyConditionExpression": Key("PK").eq(pk)}
            while True:
                page = table.query(**args)
                items.extend(public_task(item) for item in page.get("Items", []))
                if "LastEvaluatedKey" not in page:
                    break
                args["ExclusiveStartKey"] = page["LastEvaluatedKey"]
            return response(200, {"tasks": items})

        if route_key == "POST /tasks":
            fields = validated_fields(read_body(event), creating=True)
            task_id = str(uuid.uuid4())
            timestamp = now_iso()
            item = {
                "PK": pk,
                "SK": f"TASK#{task_id}",
                "taskId": task_id,
                "description": "",
                "status": "todo",
                "priority": "medium",
                "createdAt": timestamp,
                "updatedAt": timestamp,
                **fields,
            }
            table.put_item(
                Item=item,
                ConditionExpression="attribute_not_exists(PK) AND attribute_not_exists(SK)",
            )
            return response(201, {"task": public_task(item)})

        if route_key in ("PATCH /tasks/{taskId}", "DELETE /tasks/{taskId}"):
            path_parameters = event.get("pathParameters") or {}
            key = task_key(pk, path_parameters.get("taskId"))
            if key is None:
                return error(404, "Task not found")

            if route_key.startswith("PATCH "):
                fields = validated_fields(read_body(event))
                fields["updatedAt"] = now_iso()
                names = {f"#f{i}": name for i, name in enumerate(fields)}
                values = {f":v{i}": value for i, value in enumerate(fields.values())}
                updates = ", ".join(
                    f"#f{i} = :v{i}" for i in range(len(fields))
                )
                result = table.update_item(
                    Key=key,
                    UpdateExpression=f"SET {updates}",
                    ExpressionAttributeNames=names,
                    ExpressionAttributeValues=values,
                    ConditionExpression="attribute_exists(PK) AND attribute_exists(SK)",
                    ReturnValues="ALL_NEW",
                )
                return response(200, {"task": public_task(result["Attributes"])})

            table.delete_item(
                Key=key,
                ConditionExpression="attribute_exists(PK) AND attribute_exists(SK)",
            )
            return response(204)

        return error(404, "Route not found")

    except ValueError as exc:
        return error(400, str(exc))
    except ClientError as exc:
        if exc.response.get("Error", {}).get("Code") == "ConditionalCheckFailedException":
            return error(404, "Task not found")
        logger.exception("DynamoDB operation failed")
        return error(500, "Internal server error")
    except Exception:
        logger.exception("Unexpected Lambda error")
        return error(500, "Internal server error")
