// Prints the total code coverage from a JaCoCo XML report as a Markdown table
// Usage: node coverage-summary.mjs <path to jacoco.xml>
import { readFileSync } from "node:fs";

const COUNTERS = { LINE: "Lines", BRANCH: "Branches", INSTRUCTION: "Instructions", METHOD: "Methods", CLASS: "Classes" };

const report = readFileSync(process.argv[2], "utf8");
// The counters of the whole report follow the last package
const totals = report.slice(report.lastIndexOf("</package>"));

console.log("## Code coverage\n");
console.log("| Metric | Coverage | Covered | Missed | Total |");
console.log("|:--|--:|--:|--:|--:|");
for (const [type, label] of Object.entries(COUNTERS)) {
  const counter = totals.match(new RegExp(`<counter type="${type}" missed="(\\d+)" covered="(\\d+)"/>`));
  if (!counter) {
    throw new Error(`Counter ${type} not found in ${process.argv[2]}`);
  }
  const missed = Number(counter[1]);
  const covered = Number(counter[2]);
  const total = missed + covered;
  // Rounded down, so that 100 % is displayed only when nothing is missed
  const percentage = (Math.floor((covered * 1000) / total) / 10).toFixed(1);
  console.log(`| ${label} | ${percentage} % | ${covered} | ${missed} | ${total} |`);
}
