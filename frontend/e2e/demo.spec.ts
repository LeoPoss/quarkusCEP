import { expect, test, type Page } from "@playwright/test";

const API = "http://localhost:8080";

type Constraint = {
    type: string;
    name: string;
    activation: string;
    activationType?: "Sig" | "Tsk";
    target?: string;
    condition?: { param: string; op: string; value: string };
};

async function createConstraint(page: Page, c: Constraint) {
    const form = page.locator(".card").filter({ hasText: "Create Constraint" });

    await form.getByRole("button").first().click();
    await page.getByRole("option", { name: c.type, exact: true }).click();
    await form.getByPlaceholder("Name").fill(c.name);
    const actInput = c.target ? form.getByPlaceholder("Activation") : form.getByPlaceholder("Event");
    await actInput.fill(c.activation);
    await form.getByRole("radio", { name: c.activationType ?? "Tsk" }).first().click();
    if (c.target) {
        await form.getByPlaceholder("Target").fill(c.target);
    }

    if (c.condition) {
        await form.getByText("Conditions").click();
        await form.getByPlaceholder("param").first().fill(c.condition.param);
        await form.getByRole("button", { name: /op/ }).first().click();
        await page.getByRole("option", { name: c.condition.op, exact: true }).click();
        await form.getByPlaceholder("val").first().fill(c.condition.value);
    }

    await form.getByRole("button", { name: "Create Constraint" }).click();
    await expect(page.getByText(`Constraint "${c.name}" created`)).toBeVisible();
}

async function injectSignal(page: Page, name: string, key: string, value: string) {
    await page.getByPlaceholder("Signal Name").fill(name);
    await page.getByPlaceholder("Key", { exact: true }).fill(key);
    await page.getByPlaceholder("Value", { exact: true }).fill(value);
    await page.getByRole("button", { name: "Inject Signal" }).click();
}

const taskRow = (page: Page, task: string) =>
    page.getByRole("row").filter({ has: page.getByText(task, { exact: true }) });

async function completeTask(page: Page, task: string) {
    await expect(taskRow(page, task)).toContainText("READY");
    await taskRow(page, task).getByRole("button", { name: "Complete Task" }).click();
}

async function expectConstraintStatus(page: Page, name: string, status: string) {
    await expect
        .poll(async () => {
            const all: { name: string; status: string }[] = await (await page.request.get(`${API}/constraints`)).json();
            return all.find((c) => c.name === name)?.status;
        })
        .toBe(status);
}

test("order fulfilment process instance", async ({ page }) => {
    await page.request.post(`${API}/esper/reset`);
    await page.goto("/");

    // 1. Model: Response(Order, Inspect), Precedence(Inspect, Ship), Precedence(Temp[temp < 50], Restart)
    await createConstraint(page, { type: "Response", name: "OrderNeedsInspect", activation: "Order", target: "Inspect" });
    await createConstraint(page, { type: "Precedence", name: "InspectBeforeShip", activation: "Inspect", target: "Ship" });
    await createConstraint(page, {
        type: "Precedence",
        name: "CoolBeforeRestart",
        activation: "Temp",
        activationType: "Sig",
        target: "Restart",
        condition: { param: "temp", op: "<", value: "50" },
    });

    await expect(taskRow(page, "Order")).toContainText("READY");
    await expect(taskRow(page, "Ship")).toContainText("BLOCKED");
    await expect(taskRow(page, "Restart")).toContainText("BLOCKED");

    // 2. Instance: order placed, machine still hot
    await completeTask(page, "Order");
    await expectConstraintStatus(page, "OrderNeedsInspect", "TEMPORARY_VIOLATION");
    await injectSignal(page, "Temp", "temp", "95");
    await expect(taskRow(page, "Restart")).toContainText("current: 95");
    await expect(taskRow(page, "Restart")).toContainText("BLOCKED");

    // 3. Inspect unblocks Ship, cooling unblocks Restart
    await completeTask(page, "Inspect");
    await expectConstraintStatus(page, "OrderNeedsInspect", "FULFILLED");
    await expect(taskRow(page, "Ship")).toContainText("READY");
    await injectSignal(page, "Temp", "temp", "40");
    await expect(taskRow(page, "Restart")).toContainText("READY");

    // 4. Finish instance
    await completeTask(page, "Ship");
    await completeTask(page, "Restart");
    await expectConstraintStatus(page, "InspectBeforeShip", "FULFILLED");
    await expectConstraintStatus(page, "CoolBeforeRestart", "FULFILLED");
    await expect
        .poll(async () => (await (await page.request.get(`${API}/analysis/finishability`)).json()).canFinish)
        .toBe(true);
});

test("extended declare templates and multi-cycle alternation", async ({ page }) => {
    await page.request.post(`${API}/esper/reset`);
    await page.goto("/");

    await createConstraint(page, { type: "Existence", name: "AuditRequired", activation: "Audit" });
    await createConstraint(page, { type: "AlternateResponse", name: "AltReqApprove", activation: "Request", target: "Approve" });
    await createConstraint(page, { type: "ChainPrecedence", name: "ChainApproveDeploy", activation: "Approve", target: "Deploy" });
    await createConstraint(page, { type: "NotPrecedence", name: "NoCancelAfterDeploy", activation: "Deploy", target: "Cancel" });

    // Cycle 1: Request -> Request is blocked by AlternateResponse until Approve runs
    await expect(taskRow(page, "Deploy")).toContainText("BLOCKED");
    await completeTask(page, "Request");
    await expectConstraintStatus(page, "AltReqApprove", "TEMPORARY_VIOLATION");
    await expect(taskRow(page, "Request")).toContainText("BLOCKED");

    await completeTask(page, "Approve");
    await expectConstraintStatus(page, "AltReqApprove", "FULFILLED");
    await expect(taskRow(page, "Deploy")).toContainText("READY");

    // Deploy immediately after Approve satisfies ChainPrecedence, and blocks Cancel via NotPrecedence
    await completeTask(page, "Deploy");
    await expectConstraintStatus(page, "ChainApproveDeploy", "FULFILLED");
    await expect(taskRow(page, "Cancel")).toContainText("BLOCKED");

    // Cycle 2: Request -> Approve again, plus Audit to fulfill Existence
    await completeTask(page, "Request");
    await expectConstraintStatus(page, "AltReqApprove", "TEMPORARY_VIOLATION");
    await completeTask(page, "Approve");
    await expectConstraintStatus(page, "AltReqApprove", "FULFILLED");
    await completeTask(page, "Audit");
    await expectConstraintStatus(page, "AuditRequired", "FULFILLED");

    await expect
        .poll(async () => (await (await page.request.get(`${API}/analysis/finishability`)).json()).canFinish)
        .toBe(true);
});
