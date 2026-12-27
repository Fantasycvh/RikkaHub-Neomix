function intInRange(v, max, name) {
  if (!Number.isInteger(v) || v < 0 || v >= max) {
    throw new RangeError(`${name} must be integer in [0, ${max - 1}], got ${v}`)
  }
  return v
}

function asIntArray(v, max, name) {
  if (v == null) return []
  const arr = Array.isArray(v) ? v : [v]
  const seen = new Set()
  return arr.map(x => {
    const q = intInRange(x, max, name)
    if (seen.has(q)) throw new RangeError(`Duplicate qubit ${q} in ${name}`)
    seen.add(q)
    return q
  })
}

export function compileQuantum(spec) {
  if (!spec || typeof spec !== 'object') throw new TypeError('Quantum circuit spec must be an object')
  let qubitLabels
  if (Number.isInteger(spec.qubits) && spec.qubits >= 1 && spec.qubits <= 32) {
    qubitLabels = Array.from({length: spec.qubits}, () => '|0⟩')
  } else if (Array.isArray(spec.qubits) && spec.qubits.length >= 1 && spec.qubits.length <= 32) {
    qubitLabels = spec.qubits.map(q => String(q))
  } else {
    throw new RangeError('qubits must be integer 1..32 or non-empty label array')
  }
  const n = qubitLabels.length
  const hasExplicitTime = (spec.ops ?? []).some(op => op && op.t !== undefined)
  const expanded = []
  let runningT = -1

  for (const [idx, raw] of (spec.ops ?? []).entries()) {
    if (!raw || typeof raw !== 'object') throw new TypeError(`Invalid quantum op at ${idx}`)
    let t = null
    if (hasExplicitTime) {
      if (raw.t !== undefined) {
        if (!Number.isInteger(raw.t) || raw.t < 0) throw new RangeError(`Invalid time column t: ${raw.t}`)
        t = raw.t
      } else {
        t = runningT + 1
      }
      runningT = Math.max(runningT, t)
    }

    const rawType = raw.type ? String(raw.type).toLowerCase() : null
    const rawGate = raw.gate != null ? String(raw.gate) : (rawType === 'swap' ? 'SWAP' : (rawType === 'measure' ? 'measure' : ''))
    const gateUpper = rawGate.toUpperCase()
    const isMeasure = rawType === 'measure' || gateUpper === 'MEASURE' || gateUpper === 'M'
    const isSwap = rawType === 'swap' || gateUpper === 'SWAP'
    const isCnotAlias = gateUpper === 'CNOT' || gateUpper === 'CX'

    const controls = asIntArray(raw.controls ?? raw.ctrl, n, 'ctrl')
    const targets = asIntArray(raw.targets ?? raw.target ?? raw.q, n, 'target')
    for (const c of controls) {
      if (targets.includes(c)) throw new RangeError(`Qubit ${c} cannot be both control and target`)
    }

    if (isMeasure) {
      if (controls.length > 0) throw new RangeError('Measurement cannot take quantum control qubits')
      if (targets.length === 0) throw new RangeError('Measurement requires at least one target qubit')
      const useClassical = raw.classical !== undefined ? !!raw.classical : !!spec.classical
      for (const q of targets) {
        expanded.push({kind: 'measure', q, useClassical, t, order: expanded.length})
      }
      continue
    }

    if (isSwap) {
      if (targets.length !== 2) throw new RangeError('SWAP requires exactly 2 targets')
      expanded.push({
        kind: 'gate', gate: 'SWAP', controls, targets,
        isControlled: controls.length > 0, isAdjoint: !!raw.adjoint,
        displayArgs: raw.arg != null ? String(raw.arg) : (raw.angle != null ? String(raw.angle) : undefined),
        t, order: expanded.length,
      })
      continue
    }

    if (!rawGate) throw new RangeError(`Missing gate name at op ${idx}`)
    if (targets.length === 0) throw new RangeError(`Gate ${rawGate} requires at least one target`)
    if (isCnotAlias && controls.length === 0) throw new RangeError(`${rawGate} requires control qubit`)

    // qviz's uncontrolled X formatter draws only targetsY[0]. Emit each X
    // independently, keeping explicit time and allowing disjoint wires in parallel.
    if (rawGate === 'X' && !controls.length && targets.length > 1) {
      for (const target of targets) {
        expanded.push({
          kind: 'gate', gate: 'X', controls, targets: [target],
          isControlled: false, isAdjoint: !!raw.adjoint, t, order: expanded.length,
        })
      }
      continue
    }

    expanded.push({
      kind: 'gate',
      gate: isCnotAlias ? 'X' : rawGate,
      controls,
      targets,
      isControlled: isCnotAlias || controls.length > 0,
      isAdjoint: !!raw.adjoint,
      displayArgs: raw.arg != null ? String(raw.arg) : (raw.angle != null ? String(raw.angle) : undefined),
      t,
      order: expanded.length,
    })
  }

  // Assign classical bit indices per measured qubit when classical lines are enabled.
  const classicalCount = new Array(n).fill(0)
  const operations = []
  const opMeta = []
  for (const item of expanded) {
    if (item.kind === 'measure') {
      const cTargets = item.useClassical ? [{type: 1, qId: item.q, cId: classicalCount[item.q]++}] : []
      operations.push({
        gate: 'Measure',
        isMeasurement: true,
        isConditional: false,
        isControlled: false,
        isAdjoint: false,
        controls: [{qId: item.q}],
        targets: cTargets,
      })
      opMeta.push({regs: [item.q], t: item.t, order: item.order})
    } else {
      operations.push({
        gate: item.gate,
        displayArgs: item.displayArgs,
        isMeasurement: false,
        isConditional: false,
        isControlled: item.isControlled,
        isAdjoint: item.isAdjoint,
        controls: item.controls.map(qId => ({qId})),
        targets: item.targets.map(qId => ({qId})),
      })
      opMeta.push({regs: [...item.controls, ...item.targets], t: item.t, order: item.order})
    }
  }

  const qubits = qubitLabels.map((_, id) => ({
    id,
    numChildren: classicalCount[id] > 0 ? classicalCount[id] : undefined,
  }))

  let alignedCols = null
  let opColumns = new Array(operations.length).fill(0)

  if (hasExplicitTime) {
    const distinctTs = [...new Set(opMeta.map(m => m.t))].sort((a, b) => a - b)
    const tToCol = new Map(distinctTs.map((tVal, c) => [tVal, c]))
    const numCols = distinctTs.length
    alignedCols = Array.from({length: n}, () => new Array(numCols).fill(null))
    const colSpans = Array.from({length: numCols}, () => [])
    for (let i = 0; i < opMeta.length; i++) {
      const m = opMeta[i]
      const col = tToCol.get(m.t)
      const minQ = Math.min(...m.regs), maxQ = Math.max(...m.regs)
      for (const [a, b] of colSpans[col]) {
        if (!(maxQ < a || minQ > b)) {
          throw new RangeError(`Overlapping operations at time column t=${m.t}`)
        }
      }
      colSpans[col].push([minQ, maxQ])
      for (let q = minQ; q <= maxQ; q++) alignedCols[q][col] = i
      opColumns[i] = col
    }
  } else {
    // Topological greedy packing identical to qviz _groupOperations + _alignOps.
    const nextFree = new Array(n).fill(0)
    for (let i = 0; i < opMeta.length; i++) {
      const minQ = Math.min(...opMeta[i].regs), maxQ = Math.max(...opMeta[i].regs)
      let col = 0
      for (let q = minQ; q <= maxQ; q++) col = Math.max(col, nextFree[q])
      for (let q = minQ; q <= maxQ; q++) nextFree[q] = col + 1
      opColumns[i] = col
    }
  }

  return {qubits, qubitLabels, operations, hasExplicitTime, alignedCols, opColumns}
}
