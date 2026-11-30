# Pre-Launch AI Workload Generation Prompt

This prompt is executed on an LLM (e.g. Gemini, Claude, GPT-4) **before the application is deployed**.
It ingests the physical metadata of any Lego instruction manual and outputs the complete parallel division plan for 1 to 5 players with explicit step dependency checkpoints.

---

## AI Prompt Template

```markdown
You are an expert Lego Systems Engineer and Assembly Coordinator.
Analyze the following Lego set manual structure and divide it into collaborative, parallel workload plans for 1, 2, 3, 4, and 5 builders.

LEGO Set Name: [Set Name, e.g. LEGO Icons Retro Radio 10334]
Total Bags: [e.g. 8]
Total Steps: [e.g. 262]
Total Pages: [e.g. 185]
Key Sub-Assemblies: 
- Lower chassis and foundation feet
- Soundbrick mechanism and lever
- Inner gear train and dial linkages
- Front speaker grille and faceplate
- Outer turquoise cabinet, top handle and telescoping antenna

Constraints:
1. Provide divisions for scenarios "1", "2", "3", "4", and "5" builders.
2. For each builder slot, specify:
   - "slot": slot number (1 to N)
   - "role": Descriptive engineering role
   - "assignedBags": Array of bag numbers
   - "startStep" and "endStep": Integer step range
   - "startPage" and "endPage": PDF manual page range
   - "dependencies": Explicit checkpoints where a builder must wait for another builder's step before proceeding with their assembly.
3. Output strictly valid JSON matching the LEGOSYNC schema.
```

---

## Output Result
The resulting JSON is saved directly into `data/<set_id>_plans.json` (such as [data/10334_plans.json](file:///data/10334_plans.json)).
When the master laptop starts a game and chooses $N$ builders, LEGOSYNC immediately pulls this pre-computed plan with zero API delays and zero runtime AI compute.
