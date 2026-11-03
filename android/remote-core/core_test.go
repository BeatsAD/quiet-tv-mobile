package main

import (
	"bytes"
	"os"
	"path/filepath"
	"tailscale.com/ipn"
	"testing"
)

func TestSealedStateAndTombstone(t *testing.T) {
	dir := t.TempDir()
	key := bytes.Repeat([]byte{9}, 32)
	s, e := newStore(dir, key)
	if e != nil {
		t.Fatal(e)
	}
	id := ipn.StateKey("fixture")
	secret := []byte("fixture-node-private-key")
	if e = s.WriteState(id, secret); e != nil {
		t.Fatal(e)
	}
	raw, e := os.ReadFile(s.path(id))
	if e != nil || bytes.Contains(raw, secret) {
		t.Fatal("plaintext state")
	}
	got, e := s.ReadState(id)
	if e != nil || !bytes.Equal(got, secret) {
		t.Fatal("readback")
	}
	other := ipn.StateKey("different")
	if e = os.WriteFile(s.path(other), raw, 0600); e != nil {
		t.Fatal(e)
	}
	if _, e = s.ReadState(other); e == nil {
		t.Fatal("name substitution")
	}
	raw[len(raw)-1] ^= 1
	os.WriteFile(s.path(id), raw, 0600)
	if _, e = s.ReadState(id); e == nil {
		t.Fatal("tamper")
	}
	if e = s.WriteState(id, nil); e != nil {
		t.Fatal(e)
	}
	if _, e = s.ReadState(id); e != ipn.ErrStateNotExist {
		t.Fatal("tombstone")
	}
	if _, e = os.Stat(filepath.Join(dir, "fixture")); !os.IsNotExist(e) {
		t.Fatal("raw key filename")
	}
}
func TestBoundAddressValidation(t *testing.T) {
	for _, v := range []string{"127.0.0.1", "192.168.1.2", "8.8.8.8", "example.com", "100.63.255.255"} {
		if allowedIP(v) {
			t.Fatal(v)
		}
	}
	for _, v := range []string{"100.64.0.1", "100.127.255.254", "fd7a:115c:a1e0::1"} {
		if !allowedIP(v) {
			t.Fatal(v)
		}
	}
}
