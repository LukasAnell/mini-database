{
  description = "mini-database: Maven + JDK 25 dev shell";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = nixpkgs.legacyPackages.${system};
    in {
      devShells.${system}.default = pkgs.mkShell {
        packages = [ pkgs.jdk25 pkgs.maven ];
        # The maven wrapper keeps an existing JAVA_HOME, so this makes
        # mvn run on JDK 25 instead of its default JDK 21.
        shellHook = ''
          export JAVA_HOME=${pkgs.jdk25}/lib/openjdk
        '';
      };
    };
}
