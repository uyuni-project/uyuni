// SPDX-FileCopyrightText: 2026 SUSE LLC
//
// SPDX-License-Identifier: MIT

/**
 * https://github.com/WasiqB/multiple-cucumber-html-reporter
 * Preserves execution order by injecting a sequence number into feature names
 * before generating the report, since the library always sorts alphabetically.
 */

const fs = require('fs');
const path = require('path');
const os = require('os');

const args = process.argv.slice(2);
const jsonDir = args[0] || '.';

// Read all Cucumber JSON files in the directory.
// Filenames contain timestamps (e.g. output_20260429143645-sanity_check.json)
// so lexicographic sort == chronological == execution order.
if (!fs.existsSync(jsonDir) || !fs.statSync(jsonDir).isDirectory()) {
  console.error(`Results directory not found or not a directory: ${jsonDir}`);
  process.exit(1);
}
const jsonFiles = fs.readdirSync(jsonDir)
  .filter(f => f.match(/^output_.*\.json$/))
  .sort()
  .map(f => path.join(jsonDir, f));

if (jsonFiles.length === 0) {
  console.error(`No output_*.json files found in: ${jsonDir}`);
  process.exit(1);
}

// Load and merge all features, injecting a zero-padded sequence number
// into each feature name so alphabetical sort == execution order.
let sequenceNumber = 0;
const allFeatures = [];

for (const file of jsonFiles) {
  try {
    const features = JSON.parse(fs.readFileSync(file, 'utf8'));
    for (const feature of features) {
      sequenceNumber++;
      const pad = String(sequenceNumber).padStart(4, '0');
      feature.name = `${pad} - ${feature.name}`;

      for (const scenario of (feature.elements || [])) {
        // Rescue screenshot embeddings from hooks before stripping them.
        // Cucumber Ruby attaches screenshots inside after hooks on failure —
        // we move them onto the failed step so they appear in the report.
        const hookEmbeddings = [];
        for (const hook of [...(scenario.before || []), ...(scenario.after || [])]) {
          for (const embedding of (hook.embeddings || [])) {
            if (embedding.mime_type === 'image/png' || embedding.media_type === 'image/png') {
              hookEmbeddings.push(embedding);
            }
          }
        }
        if (hookEmbeddings.length > 0) {
          const failedStep = (scenario.steps || []).find(s => s.result?.status === 'failed');
          if (failedStep) {
            failedStep.embeddings = [...(failedStep.embeddings || []), ...hookEmbeddings];
          }
        }

        // Convert step.output (array of strings from Ruby `puts`) to embeddings
        // so the library renders them for all step statuses (including passed).
        // The library ignores step.output but renders step.embeddings with
        // mime_type "text/plain" as "Log" attachments.
        for (const step of (scenario.steps || [])) {
          if (Array.isArray(step.output) && step.output.length > 0) {
            const text = step.output.join('\n');
            step.embeddings = step.embeddings || [];
            step.embeddings.push({
              data: Buffer.from(text).toString('base64'),
              mime_type: 'text/plain',
            });
            delete step.output;
          }
        }

        // Strip passed/skipped hooks to remove visual noise and fix false failures
        // in the Jenkins Cucumber plugin. Failed hooks (and hooks with no result)
        // are kept so they remain visible in the report for debugging.
        const safeStatuses = ['passed', 'skipped'];
        scenario.before = (scenario.before || []).filter(h => !safeStatuses.includes(h.result?.status));
        scenario.after  = (scenario.after  || []).filter(h => !safeStatuses.includes(h.result?.status));
        for (const step of (scenario.steps || [])) {
          step.after = (step.after || []).filter(h => !safeStatuses.includes(h.result?.status));
          if (step.after.length === 0) delete step.after;
        }
        if (scenario.before.length === 0) delete scenario.before;
        if (scenario.after.length === 0)  delete scenario.after;
      }
    }
    allFeatures.push(...features);
  } catch (e) {
    console.warn(`Skipping bad JSON file: ${file} — ${e.message}`);
  }
}

console.log(`Loaded ${allFeatures.length} features from ${jsonFiles.length} JSON files.`);

// Write the merged file into a dedicated temp directory.
const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'cucumber-report-'));
const mergedJsonPath = path.join(tmpDir, 'ordered_report.json');
fs.writeFileSync(mergedJsonPath, JSON.stringify(allFeatures));

// The reporter is ESM-only since 4.0 and generate() is async, so load it with import().
(async () => {
  try {
    const report = await import('multiple-cucumber-html-reporter');
    await report.generate({
      jsonDir: tmpDir,        // only our merged file lives here — no duplicates
      jsonFile: mergedJsonPath,
      reportPath: 'cucumber_report',
      reportName: 'Uyuni/Head Testsuite',
      displayDuration: true,
      durationInMS: false,
      displayReportTime: true,
      hideMetadata: true,
      ignoreBadJsonFile: true,
      // 3.x is CommonJS (has a default export) and wants { title, data }; 4.x is ESM-only
      // and wants flat fields.
      customData: 'default' in report
        ? {
          title: 'Run info',
          data: [
            { label: 'Product',  value: 'Uyuni/Head' },
            { label: 'Platform', value: 'x86_64' },
          ]
        }
        : { Product: 'Uyuni/Head', Platform: 'x86_64' }
    });
  } finally {
    // Always clean up the temp directory
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
})().catch(e => {
  console.error(e);
  process.exit(1);
});
