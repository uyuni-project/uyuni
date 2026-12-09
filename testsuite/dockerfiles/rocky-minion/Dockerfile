# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: MIT

FROM rockylinux/rockylinux:10@sha256:d24beedc58f79b9e0e9289fedaa4fcbcbe692b1438883a86f177fd7c51053ca8
COPY uyuni-tools-pool.repo /etc/yum.repos.d
RUN yum -y install dnf-plugins-core openssh-server venv-salt-minion openssh-clients iproute iputils hostname openscap-utils scap-security-guide-redhat udev dmidecode tar \
      golang-github-prometheus-node_exporter
COPY test_repo_rpm_pool.repo /etc/yum.repos.d
COPY etc_pam.d_sshd /etc/pam.d/sshd
CMD ssh-keygen -A && /usr/sbin/sshd -De
