// Insert inside the market owner's scope; read-only. The owner retains all journal/recovery authority.
  function assetFenceStatus(player) {
    if (busy || building) return 'BUSY';
    try {
      // No fallback to an older primary: missing, malformed or disagreeing copies provide no CLEAR proof.
      var a = read(PATH), b = read(MIRROR);
      if (!a || !b || canonical(a) !== canonical(b)) return 'UNKNOWN';
      var tx = a.transaction;
      if (typeof tx === 'undefined') return 'CLEAR';
      if (!tx || typeof tx !== 'object' || Array.isArray(tx)) return 'UNKNOWN';
      if (!tx.id || String(UUID.fromString(String(tx.id))) !== String(tx.id) || !Array.isArray(tx.accounts) ||
          !tx.next || !Array.isArray(tx.next.orders) || !tx.next.pending || typeof tx.next.pending !== 'object' || Array.isArray(tx.next.pending)) return 'UNKNOWN';
      var owners = {}, valid = true;
      tx.accounts.forEach(function (account) {
        var id = String(account.owner), value = Number(account.balance);
        if (String(UUID.fromString(id)) !== id || owners[id] || typeof account.saved !== 'boolean' || typeof account.balance !== 'number' ||
            !Array.isArray(account.slots) || account.slots.length !== 36 || account.slots.some(function (slot) { return typeof slot !== 'string'; }) ||
            !isFinite(value) || value < 0 || value > 2000000000 || Math.floor(value) !== value) valid = false;
        owners[id] = true;
      });
      if (!valid) return 'UNKNOWN';
      return owners[String(player.getUUID())] ? 'BUSY' : 'CLEAR';
    } catch (err) { return 'UNKNOWN'; }
  }
