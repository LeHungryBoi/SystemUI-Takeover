package com.wide.takeover;

interface IKeystoreVerifier {
    byte[] sign(in byte[] challenge);
}
