"""C-6-6: 現行revisionからService deploymentを安全に識別する純粋関数。"""
from copy import deepcopy


def scoped_arn(value, prefix):
    return isinstance(value, str) and value.startswith(prefix) and bool(value[len(prefix):])


def resolve(v, history, ep, cluster, name):
    scope = cluster + "/" + name
    dp = ep + "service-deployment/" + scope + "/"
    rp = ep + "service-revision/" + scope + "/"
    current = v.get("currentServiceRevisions")
    if not isinstance(current, list) or len(current) != 1 or not isinstance(current[0], dict):
        raise ValueError("current_revision_count")
    rev = current[0]
    revision = rev.get("arn")
    if not scoped_arn(revision, rp) or tuple(rev.get(k) for k in (
            "requestedTaskCount", "runningTaskCount", "pendingTaskCount")) != (1, 1, 0):
        raise ValueError("current_revision_invalid")
    if history.get("nextToken"):
        raise ValueError("history_incomplete")
    items = history.get("serviceDeployments")
    if not isinstance(items, list) or not items:
        raise ValueError("history_empty")
    for item in items:
        if (not isinstance(item, dict) or item.get("serviceArn") != ep + "service/" + scope
                or item.get("clusterArn") != ep + "cluster/" + cluster
                or not scoped_arn(item.get("serviceDeploymentArn"), dp)
                or not scoped_arn(item.get("targetServiceRevisionArn"), rp)):
            raise ValueError("history_scope_invalid")
    candidates = [item for item in items if item["targetServiceRevisionArn"] == revision]
    # 任意項目が存在する場合は矛盾や不正形式を無視しない。
    if "currentServiceDeployment" in v:
        direct = v["currentServiceDeployment"]
        if not scoped_arn(direct, dp):
            raise ValueError("direct_arn_invalid")
        candidates = [item for item in candidates if item["serviceDeploymentArn"] == direct]
        source = "direct_and_revision"
    else:
        source = "current_revision_history"
    # SUCCESSFULで絞る前に一意性を確認し、過去の成功を誤採用しない。
    if len(candidates) != 1:
        raise ValueError("deployment_candidate_count")
    item = candidates[0]
    if item.get("status") != "SUCCESSFUL":
        raise ValueError("deployment_not_successful")
    return item["serviceDeploymentArn"], revision, source


def self_test(check):
    ep = "arn:aws:ecs:ap-northeast-1:123456789012:"
    cluster, name = "fixture-cluster", "fixture-service"
    scope = cluster + "/" + name
    dp, rp = (ep + kind + "/" + scope + "/" for kind in ("service-deployment", "service-revision"))
    v = {"currentServiceRevisions": [{"arn": rp + "2", "requestedTaskCount": 1,
                                      "runningTaskCount": 1, "pendingTaskCount": 0}]}
    def entry(d, r, status="SUCCESSFUL"):
        return {"serviceArn": ep + "service/" + scope, "clusterArn": ep + "cluster/" + cluster,
                "serviceDeploymentArn": dp + d, "targetServiceRevisionArn": rp + r, "status": status}
    h = {"serviceDeployments": [entry("old", "1"), entry("new", "2")]}
    def run(service, history):
        return resolve(service, history, ep, cluster, name)
    def rejected(label, service, history, expected):
        try:
            run(service, history)
        except ValueError as exc:
            check(label, str(exc) == expected)
        else:
            check(label, False)
    check("fixture_missing_direct_resolved", run(v, h) == (dp + "new", rp + "2", "current_revision_history"))
    check("fixture_history_order_independent", run(v, {"serviceDeployments": list(reversed(h["serviceDeployments"]))}) == run(v, h))
    direct = dict(v, currentServiceDeployment=dp + "new")
    check("fixture_direct_resolved", run(direct, h) == (dp + "new", rp + "2", "direct_and_revision"))
    rejected("fixture_direct_conflict", dict(v, currentServiceDeployment=dp + "old"), h, "deployment_candidate_count")
    rejected("fixture_direct_invalid", dict(v, currentServiceDeployment=""), h, "direct_arn_invalid")
    rejected("fixture_direct_null", dict(v, currentServiceDeployment=None), h, "direct_arn_invalid")
    rejected("fixture_missing_revision", {}, h, "current_revision_count")
    rejected("fixture_multiple_revisions", {"currentServiceRevisions": v["currentServiceRevisions"] * 2}, h, "current_revision_count")
    bad = deepcopy(v)
    bad["currentServiceRevisions"][0]["runningTaskCount"] = 0
    rejected("fixture_revision_counts", bad, h, "current_revision_invalid")
    bad = deepcopy(v)
    bad["currentServiceRevisions"][0]["arn"] = rp + ""
    rejected("fixture_revision_arn", bad, h, "current_revision_invalid")
    rejected("fixture_next_page", v, dict(h, nextToken="more"), "history_incomplete")
    rejected("fixture_empty_history", v, {"serviceDeployments": []}, "history_empty")
    rejected("fixture_no_candidate", v, {"serviceDeployments": [entry("old", "1")]}, "deployment_candidate_count")
    rejected("fixture_ambiguous", v, {"serviceDeployments": h["serviceDeployments"] + [entry("other", "2", "STOPPED")]}, "deployment_candidate_count")
    rejected("fixture_unsuccessful", v, {"serviceDeployments": [entry("new", "2", "IN_PROGRESS")]}, "deployment_not_successful")
    bad = deepcopy(h)
    bad["serviceDeployments"][1]["clusterArn"] = ep + "cluster/other"
    rejected("fixture_wrong_cluster", v, bad, "history_scope_invalid")
    bad = deepcopy(h)
    bad["serviceDeployments"][1]["serviceArn"] = ep + "service/other"
    rejected("fixture_wrong_service", v, bad, "history_scope_invalid")
    bad = deepcopy(h)
    bad["serviceDeployments"][1]["serviceDeploymentArn"] = dp
    rejected("fixture_wrong_deployment_arn", v, bad, "history_scope_invalid")
