"""Render a read-only review of collected model calls and agent verdicts."""

import json
import os
from collections import Counter
from pathlib import Path
from urllib.parse import quote


def cell(value):
    if value is None or value == "":
        return "—"
    if not isinstance(value, str):
        value = json.dumps(value, ensure_ascii=False, separators=(", ", ": "))
    return value.replace("|", "&#124;").replace("\r\n", "\n").replace("\n", "<br>")


def row(*values):
    return "| " + " | ".join(map(cell, values)) + " |"


def link(reference, label, directory):
    if not reference or not Path(reference).is_file():
        return "—"
    path = Path(reference).resolve()
    try:
        address = Path(os.path.relpath(path, directory.resolve())).as_posix()
    except ValueError:
        address = path.as_uri()
    return f"[{label}]({quote(address, safe='/:')})"


def agency_readback(turn):
    verdict = turn.get("agentVerdict", {})
    return verdict.get("observed"), verdict.get("first"), verdict.get("final"), verdict.get("cause")


def call_settings(call):
    settings = {key: call[key] for key in ("providerId", "modelConfigId", "outputMode") if call.get(key)}
    for field, response in (("requestReference", False), ("responseReference", True)):
        reference = call.get(field)
        if not reference or not Path(reference).is_file():
            continue
        try:
            payload = json.loads(Path(reference).read_bytes())
        except ValueError:
            continue
        if not isinstance(payload, dict):
            continue
        if response and "model" in payload:
            settings["reportedModel"] = payload["model"]
        if not response:
            selected = {name: payload[name] for name in (
                "model", "temperature", "top_p", "seed", "max_tokens", "max_completion_tokens",
                "reasoning_effort", "tool_choice", "parallel_tool_calls", "response_format", "stream"
            ) if name in payload}
            settings.update(selected)
    return settings or None


def markdown(evidence, directory):
    config = evidence.get("configuration", {})
    lines = ["# Отчёт по AI-чату", "", "## Конфигурация", ""]
    for key, value in config.items():
        lines.append(f"- **{cell(key)}** {cell(value)}")
    manifest = evidence.get("manifest", {})
    for key in ("corpusVersion", "corpusSha256", "coverage", "selection", "excludedCases", "limits"):
        if key in manifest:
            lines.append(f"- **{key}** {cell(manifest[key])}")
    turns = [(trial, turn, turn.get("turnNumber", number))
             for trial in evidence["trials"] for number, turn in enumerate(trial["turns"], 1)]
    lines += ["", "## Расход по кейсам", "",
              row("Кейс", "Записи вызовов", "Пар тел", "Известные входные / выходные токены", "Без учёта токенов"),
              row(*(["---"] * 5))]
    for case in dict.fromkeys(trial["caseId"] for trial in evidence["trials"]):
        calls = [call for trial, turn, _ in turns if trial["caseId"] == case for call in turn.get("calls", [])]
        usage = [call["usage"] for call in calls if call.get("usage")
                 and all(type(call["usage"].get(key)) is int for key in ("inputTokens", "outputTokens"))]
        coverage = Counter(call.get("captureStatus") for call in calls)
        tokens = " / ".join(str(sum(item[key] for item in usage)) for key in ("inputTokens", "outputTokens"))
        lines.append(row(case, len(calls), coverage["COMPLETE"], tokens if usage else None, len(calls) - len(usage)))
    lines += ["", "## Запросы пользователя", "",
              row("Кейс · повтор · ход", "Точный запрос", "Выбор в UI", "Ответ чата",
                  "Что прочитано в платформе", "Первый ответ → итог", "Причина", "Доказательства"),
              row(*(["---"] * 8))]
    for trial, turn, number in turns:
        observed, first, final, cause = agency_readback(turn)
        key = f"{trial['caseId']} · {trial['trial']} · {number}"
        pointers = [link(turn.get(name), label, directory)
                    for name, label in (("ownerBeforeReference", "до"), ("ownerAfterReference", "после"),
                                        ("receiptReference", "квитанция"))]
        prompt = turn.get("text") or (f"Планировался: {turn['plannedText']}" if turn.get("plannedText") else None)
        lines.append(row(key, prompt, turn.get("uiContext"), turn.get("assistantReply"), observed,
                         f"{first or '—'} → {final or '—'}", cause, " · ".join(pointers)))
    lines += ["", "## Все записи о вызовах модели", "",
              "Строка учёта может отражать резерв или отказ до отправки. Прочерк означает отсутствие данных.",
              "",
              row("Кейс · повтор · ход", "ID запроса / вызова", "Фаза / повод / шаг", "Настройки",
                  "Полнота / результат", "Токены / мс", "Запрос / ответ / валидатор", "Что изменилось при повторе"),
              row(*(["---"] * 8))]
    for trial, turn, number in turns:
        key = f"{trial['caseId']} · {trial['trial']} · {number}"
        diffs = {item["retryCallId"]: item for item in turn.get("retryComparisons", [])}
        for call in turn.get("calls", []):
            identity = call["callId"]
            parts = " · ".join(link(call.get(f"{name}Reference"), label, directory) for name, label in (
                ("request", "промпт"), ("response", "ответ"), ("validator", "валидатор"), ("rejection", "отказ")))
            diff = diffs.get(identity)
            delta = None
            if diff:
                delta = {"status": diff.get("status"), "previousCallId": diff.get("previousCallId"),
                         **{part: [entry["path"] for entry in (diff.get(part, {}).get("changes") or [])]
                            for part in ("request", "response")}}
            lines.append(row(key, f"{call.get('requestId') or '—'} / {identity}",
                             " / ".join(call.get(name) or "—" for name in ("phase", "purpose", "stepId")),
                             call_settings(call), " / ".join(str(call[name]) for name in (
                                 "captureStatus", "httpStatus", "status", "ledgerStatus", "errorCode", "validation") if call.get(name)),
                             {"usage": call.get("usage"), "latencyMs": call.get("latencyMs")}, parts, delta))
    lines += ["", "## Изменения при повторах"]
    for trial, turn, number in turns:
        for item in turn.get("retryComparisons", []):
            lines += ["", f"### {trial['caseId']} · {trial['trial']} · {number}",
                      "", f"{item.get('previousCallId') or '—'} → {item['retryCallId']} · {cell(item.get('status'))}",
                      "", row("Что сравниваем", "Поле", "До", "После"), row(*(["---"] * 4))]
            for part in ("request", "response"):
                diff = item.get(part, {}).get("changes")
                if diff is None:
                    lines.append(row(part, "Нет полного сравнения", None, None))
                elif not diff:
                    lines.append(row(part, "Без изменений", None, None))
                else:
                    for change in diff:
                        lines.append(row(part, change["path"], change.get("before"), change.get("after")))
    return "\n".join(lines) + "\n"
