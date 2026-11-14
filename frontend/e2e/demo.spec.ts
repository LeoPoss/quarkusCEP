import { expect, test, type Locator, type Page } from "@playwright/test";

const API = "http://localhost:8080";

type Constraint = {
    type: string;
    name: string;
    activation: string;
    activationType?: "Signal" | "Task";
    target?: string;
    withinPeriod?: string;
    condition?: Condition;
    targetCondition?: Condition;
    correlation?: { actParam: string; op: string; tgtParam: string };
    autoPayload?: string;
};

type Condition = { param: string; op: string; value: string; timer?: string };

async function chooseOperator(page: Page, group: Locator, op: string) {
    await group.getByRole("button").first().click();
    await page.getByRole("option", { name: op, exact: true }).click();
}

async function createConstraint(page: Page, c: Constraint) {
    await page.getByRole("button", { name: "New Constraint" }).click();
    const form = page.getByRole("dialog");
    // The sheet slides in on a scroll-snap scrollport; clicking mid-slide scrolls it away
    await expect(form).toBeInViewport({ ratio: 1 });

    // Required fields append "*" to their accessible name
    const field = (name: string, scope: Locator = form) =>
        scope.getByRole("textbox", {
            name: new RegExp(`^${name.replace(/[()]/g, "\\$&")}\\*?$`),
        });

    await form
        .getByRole("group", { name: "Constraint", exact: true })
        .getByRole("button")
        .first()
        .click();
    await page.getByRole("option", { name: c.type, exact: true }).click();
    await field("Name").fill(c.name);

    await field(c.target ? "Activation" : "Event").fill(c.activation);
    await form
        .getByRole("radio", { name: c.activationType ?? "Task" })
        .first()
        .click();

    if (c.target) await field("Target").fill(c.target);

    if (c.withinPeriod) await field("Deadline (s)").fill(c.withinPeriod);

    if (c.autoPayload) {
        await form.getByText("Auto-execute", { exact: true }).click();
        await field("Auto payload").fill(c.autoPayload);
    }

    if (c.condition || c.targetCondition || c.correlation) {
        await form.getByRole("button", { name: "Conditions & correlation" }).click();
    }

    for (const [legend, cond] of [
        [c.target ? "Activation condition" : "Event condition", c.condition],
        ["Target condition", c.targetCondition],
    ] as const) {
        if (cond) {
            const group = form.getByRole("group", { name: legend, exact: true });

            await field("Param", group).fill(cond.param);
            await chooseOperator(page, group, cond.op);
            await field("Value", group).fill(cond.value);

            if (cond.timer) await field("Holds for (s)", group).fill(cond.timer);
        }
    }

    if (c.correlation) {
        const group = form.getByRole("group", { name: "Correlation", exact: true });

        await field("Activation param", group).fill(c.correlation.actParam);
        await chooseOperator(page, group, c.correlation.op);
        await field("Target param", group).fill(c.correlation.tgtParam);
    }

    await form.getByRole("button", { name: "Create Constraint" }).click();
    await expect(page.getByText(`Constraint "${c.name}" created`)).toBeVisible();
}

// Signals come from sensors, not from the UI form, so the test sends them like a device would
async function injectSignal(page: Page, name: string, key: string, value: string) {
    await page.request.post(`${API}/esper/event`, {
        data: { eventType: name, payload: { [key]: value } },
    });
}

const taskRow = (page: Page, task: string) => page.getByTestId(`task-${task}`);

async function completeTask(page: Page, task: string, payload?: [string, string]) {
    const row = taskRow(page, task);
    await expect(row).toHaveAttribute("data-state", "todo");

    if (payload) {
        await row.getByRole("textbox", { name: payload[0], exact: true }).fill(payload[1]);
    }

    await row.getByRole("button", { name: "Complete Task" }).click();
}

const canFinish = async (page: Page) =>
    (await (await page.request.get(`${API}/analysis/finishability`)).json()).canFinish;

async function expectConstraintStatus(page: Page, name: string, status: string) {
    await expect
        .poll(async () => {
            const all: { name: string; status: string }[] = await (
                await page.request.get(`${API}/constraints`)
            ).json();

            return all.find((c) => c.name === name)?.status;
        })
        .toBe(status);
}

test("order fulfilment process instance", async ({ page }) => {
    await page.request.post(`${API}/esper/reset`);
    await page.goto("/");

    // 1. Model: Response(Order, Inspect), Precedence(Inspect, Ship), Precedence(Temp[temp < 50], Restart)
    await createConstraint(page, {
        type: "Response",
        name: "OrderNeedsInspect",
        activation: "Order",
        target: "Inspect",
    });
    await createConstraint(page, {
        type: "Precedence",
        name: "InspectBeforeShip",
        activation: "Inspect",
        target: "Ship",
    });
    await createConstraint(page, {
        type: "Precedence",
        name: "CoolBeforeRestart",
        activation: "Temp",
        activationType: "Signal",
        target: "Restart",
        condition: { param: "temp", op: "<", value: "50" },
    });

    await expect(taskRow(page, "Order")).toHaveAttribute("data-state", "todo");
    await expect(taskRow(page, "Ship")).toHaveAttribute("data-state", "blocked");
    await expect(taskRow(page, "Restart")).toHaveAttribute("data-state", "blocked");

    // 2. Instance: order placed, machine still hot
    await completeTask(page, "Order");
    await expectConstraintStatus(page, "OrderNeedsInspect", "TEMPORARY_VIOLATION");
    await injectSignal(page, "Temp", "temp", "95");
    await expect(taskRow(page, "Restart")).toContainText("current: 95");
    await expect(taskRow(page, "Restart")).toHaveAttribute("data-state", "blocked");

    // 3. Inspect unblocks Ship, cooling unblocks Restart
    await completeTask(page, "Inspect");
    await expectConstraintStatus(page, "OrderNeedsInspect", "FULFILLED");
    await expect(taskRow(page, "Ship")).toHaveAttribute("data-state", "todo");
    await injectSignal(page, "Temp", "temp", "40");
    await expect(taskRow(page, "Restart")).toHaveAttribute("data-state", "todo");

    // 4. Finish instance
    await completeTask(page, "Ship");
    await completeTask(page, "Restart");
    await expectConstraintStatus(page, "InspectBeforeShip", "FULFILLED");
    await expectConstraintStatus(page, "CoolBeforeRestart", "FULFILLED");
    await expect
        .poll(
            async () =>
                (await (await page.request.get(`${API}/analysis/finishability`)).json()).canFinish,
        )
        .toBe(true);
});

test("extended declare templates and multi-cycle alternation", async ({ page }) => {
    await page.request.post(`${API}/esper/reset`);
    await page.goto("/");

    await createConstraint(page, { type: "Existence", name: "AuditRequired", activation: "Audit" });
    await createConstraint(page, {
        type: "AlternateResponse",
        name: "AltReqApprove",
        activation: "Request",
        target: "Approve",
    });
    await createConstraint(page, {
        type: "ChainPrecedence",
        name: "ChainApproveDeploy",
        activation: "Approve",
        target: "Deploy",
    });
    await createConstraint(page, {
        type: "NotPrecedence",
        name: "NoCancelAfterDeploy",
        activation: "Deploy",
        target: "Cancel",
    });

    // Cycle 1: Request -> Request is blocked by AlternateResponse until Approve runs
    await expect(taskRow(page, "Deploy")).toHaveAttribute("data-state", "blocked");
    await completeTask(page, "Request");
    await expectConstraintStatus(page, "AltReqApprove", "TEMPORARY_VIOLATION");
    await expect(taskRow(page, "Request")).toHaveAttribute("data-state", "blocked");

    await completeTask(page, "Approve");
    await expectConstraintStatus(page, "AltReqApprove", "FULFILLED");
    await expect(taskRow(page, "Deploy")).toHaveAttribute("data-state", "todo");

    // Deploy immediately after Approve satisfies ChainPrecedence, and blocks Cancel via NotPrecedence
    await completeTask(page, "Deploy");
    await expectConstraintStatus(page, "ChainApproveDeploy", "FULFILLED");
    await expect(taskRow(page, "Cancel")).toHaveAttribute("data-state", "blocked");

    // Cycle 2: Request -> Approve again, plus Audit to fulfill Existence
    await completeTask(page, "Request");
    await expectConstraintStatus(page, "AltReqApprove", "TEMPORARY_VIOLATION");
    await completeTask(page, "Approve");
    await expectConstraintStatus(page, "AltReqApprove", "FULFILLED");
    await completeTask(page, "Audit");
    await expectConstraintStatus(page, "AuditRequired", "FULFILLED");

    await expect
        .poll(
            async () =>
                (await (await page.request.get(`${API}/analysis/finishability`)).json()).canFinish,
        )
        .toBe(true);
});

test("sustained overheat auto-executes cooling", async ({ page }) => {
    await page.request.post(`${API}/esper/reset`);
    await page.goto("/");

    // Response(Temp[temp > 80 for 1s], StartCooling): the system runs StartCooling itself
    await createConstraint(page, {
        type: "Response",
        name: "AutoCool",
        activation: "Temp",
        activationType: "Signal",
        target: "StartCooling",
        condition: { param: "temp", op: ">", value: "80", timer: "1" },
        autoPayload: "temp=${temp}, operator=system",
    });

    // Transient spike: back below 80 before 1 s passed, nothing happens
    await injectSignal(page, "Temp", "temp", "90");
    await injectSignal(page, "Temp", "temp", "70");
    await page.waitForTimeout(1500);
    await expectConstraintStatus(page, "AutoCool", "INIT");

    // Sustained overheat: activation after 1 s, executor completes StartCooling 2 s later
    await injectSignal(page, "Temp", "temp", "95");
    await expect
        .poll(
            async () =>
                (await (await page.request.get(`${API}/esper/trace`)).json()).map(
                    (e: { payload: Record<string, string> }) => e.payload,
                ),
            { timeout: 10_000 },
        )
        .toEqual([
            expect.objectContaining({ temp: "95", operator: "system", source: "autoexecute" }),
        ]);
    await expectConstraintStatus(page, "AutoCool", "FULFILLED");
    await expect(page.locator(".card").filter({ hasText: "Timeline" })).toContainText(
        "StartCooling",
    );
});

test("correlated order instances", async ({ page }) => {
    await page.request.post(`${API}/esper/reset`);
    await page.goto("/");

    // Every order needs a payment with the same orderId
    await createConstraint(page, {
        type: "Response",
        name: "PayPerOrder",
        activation: "Order",
        target: "Pay",
        correlation: { actParam: "orderId", op: "=", tgtParam: "orderId" },
    });

    await completeTask(page, "Order", ["orderId", "1"]);
    await expectConstraintStatus(page, "PayPerOrder", "TEMPORARY_VIOLATION");
    expect(await canFinish(page)).toBe(false);

    // Payment of another order does not count
    await completeTask(page, "Pay", ["orderId", "2"]);
    await expectConstraintStatus(page, "PayPerOrder", "TEMPORARY_VIOLATION");

    await completeTask(page, "Pay", ["orderId", "1"]);
    await expectConstraintStatus(page, "PayPerOrder", "FULFILLED");
    await expect.poll(() => canFinish(page)).toBe(true);
});

test("incident handling with chain and deadline", async ({ page }) => {
    await page.request.post(`${API}/esper/reset`);
    await page.goto("/");

    // ChainResponse(Alarm, Acknowledge) and Response[0,3](Acknowledge, Resolve)
    await createConstraint(page, {
        type: "ChainResponse",
        name: "AckRightAway",
        activation: "Alarm",
        target: "Acknowledge",
    });
    await createConstraint(page, {
        type: "Response",
        name: "ResolveIn3s",
        activation: "Acknowledge",
        target: "Resolve",
        withinPeriod: "3",
    });

    // After Alarm, Acknowledge is the only allowed next task
    await completeTask(page, "Alarm");
    await expect(taskRow(page, "Acknowledge")).toHaveAttribute("data-state", "todo");
    await expect(taskRow(page, "Resolve")).toHaveAttribute("data-state", "blocked");
    await expect(taskRow(page, "Alarm")).toHaveAttribute("data-state", "blocked");

    // Incident 1: resolved within the deadline
    await completeTask(page, "Acknowledge");
    await expectConstraintStatus(page, "AckRightAway", "FULFILLED");
    await expectConstraintStatus(page, "ResolveIn3s", "TEMPORARY_VIOLATION");
    await completeTask(page, "Resolve");
    await expectConstraintStatus(page, "ResolveIn3s", "FULFILLED");

    // Incident 2: acknowledged, but the deadline passes
    await completeTask(page, "Alarm");
    await completeTask(page, "Acknowledge");
    await expect
        .poll(
            async () => {
                const all: { name: string; status: string }[] = await (
                    await page.request.get(`${API}/constraints`)
                ).json();

                return all.find((c) => c.name === "ResolveIn3s")?.status;
            },
            { timeout: 10_000 },
        )
        .toBe("PERMANENT_VIOLATION");
    expect(await canFinish(page)).toBe(false);
});
